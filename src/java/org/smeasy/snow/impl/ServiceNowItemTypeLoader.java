package org.smeasy.snow.impl;

/*
 * Copyright (c) 2026-2027 SMEasy Runtime
 *
 * This library, SMEasy Runtime and API for ServiceNow and BMC Helix,
 * is free software ("Licensed Software"); you can redistribute it and/or modify it under the
 * terms of the GNU Lesser General Public License as published by the Free Software Foundation;
 * either version 2.1 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * including but not limited to, the implied warranty of MERCHANTABILITY, NONINFRINGEMENT,
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public License for more details.
 */

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.fasterxml.jackson.databind.JsonNode;
import org.smeasy.core.api.exception.ErrorDetails;
import org.smeasy.core.api.exception.ItemTypeNotFoundException;
import org.smeasy.core.api.schema.AttributeDefinition.EnumMode;
import org.smeasy.core.api.schema.AttributeDefinition.EnumOption;
import org.smeasy.core.api.schema.AttributeDefinition.EnumSpec;
import org.smeasy.core.api.schema.AttributeDefinition;
import org.smeasy.core.api.schema.AttributeType;
import org.smeasy.core.api.schema.ItemType;
import org.smeasy.core.http.HttpResult;
import org.smeasy.core.http.HttpTransport;
import org.smeasy.core.http.Json;
import org.smeasy.core.spi.ItemTypeLoader;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Builds table descriptions from the ServiceNow metadata tables:
 * <ol>
 * 	<li>hierarchy from <code>sys_db_object</code> (one call per level);</li>
 * 	<li>fields from <code>sys_dictionary</code> for all tables of the hierarchy (child wins), then
 * 	<code>sys_dictionary_override</code> (mandatory / read-only overrides, to verify);</li>
 * 	<li>choices from <code>sys_choice</code>; a child list replaces the parent list entirely.</li>
 * </ol>
 * Requested attributes are not used to restrict the load: the whole table is described and cached.
 */
public final class ServiceNowItemTypeLoader implements ItemTypeLoader
{
	private static final Logger log = LoggerFactory.getLogger(ServiceNowItemTypeLoader.class);

	/**
	 * Description of a table with the ServiceNow specific flags.
	 *
	 * @param type             item type
	 * @param webServiceAccess <code>false</code> if the table is not accessible through web services
	 * @param configuration    <code>true</code> for a configuration table (extending <code>sys_metadata</code>)
	 * @param displayField     display field of the table: the field marked <code>display</code> in the dictionary
	 *                         (nearest table of the hierarchy), else <code>name</code>, else <code>number</code>;
	 *                         <code>null</code> if none
	 */
	public record TableInfo(ItemType type, boolean webServiceAccess, boolean configuration, String displayField)
	{
        //nothing to be done here
	}

	private static final int PAGE = 1000;
	private static final EnumMode[] CHOICE_MODES = {EnumMode.NONE, EnumMode.DROPDOWN_WITH_NONE, EnumMode.SUGGESTION, EnumMode.DROPDOWN_WITHOUT_NONE};

	private final HttpTransport transport;
	private final ServiceNowSettings settings;
	private final ServiceNowTypeMapper types = new ServiceNowTypeMapper();

	/**
	 * Create a loader.
	 *
	 * @param transport authenticated transport
	 * @param settings  adapter settings
	 */
	public ServiceNowItemTypeLoader(HttpTransport transport, ServiceNowSettings settings)
	{
		this.transport = transport;
		this.settings = settings;
	}

	@Override
	public ItemType load(String name, Set<String> attributes)
	{
		return loadInfo(name).type();
	}

	/**
	 * Load the description of a table with its flags.
	 *
	 * @param name table name
	 * @return table description
	 * @throws ItemTypeNotFoundException if the table does not exist (or is not readable)
	 */
	public TableInfo loadInfo(String name)
	{
		List<String> hierarchy = new ArrayList<>();
		String label = null;
		boolean wsAccess = true;
		String current = name;

		while (current != null && !current.isEmpty() && !hierarchy.contains(current))
		{
			List<JsonNode> rows = fetch("sys_db_object", "name=" + current, "name,label,super_class.name,ws_access");
			if (rows.isEmpty())
			{
				if (hierarchy.isEmpty()) throw new ItemTypeNotFoundException("Table '" + name + "' not found",
						ErrorDetails.builder().connectorType(transport.config().type()).connectorName(transport.config().name()).operation("describe").itemType(name).build());
				break;
			}

			JsonNode table = rows.get(0);
			if (hierarchy.isEmpty())
			{
				label = Json.text(table, "label");
				wsAccess = !"false".equals(Json.text(table, "ws_access"));
			}

			hierarchy.add(current);
			current = Json.text(table, "super_class.name");
		}

		String tables = String.join(",", hierarchy);
		String[] display = new String[1];
		Map<String, AttributeDefinition> fields = fields(hierarchy, tables, display);
		applyOverrides(hierarchy, tables, fields);
		applyChoices(hierarchy, tables, fields);

		ItemType type = new ItemType(name, label != null ? label : name, hierarchy, new ArrayList<>(new TreeMap<>(fields).values()));
		String displayField = display[0];
		if (displayField == null && fields.containsKey("name")) displayField = "name";
		if (displayField == null && fields.containsKey("number")) displayField = "number";

		log.debug("[{}] table {} ({}): hierarchy {}, {} field(s), display field {}, web services {}", transport.config().name(), name, label, hierarchy,
				fields.size(), displayField, wsAccess ? "allowed" : "not allowed");
		return new TableInfo(type, wsAccess, hierarchy.contains("sys_metadata"), displayField);
	}

	private Map<String, AttributeDefinition> fields(List<String> hierarchy, String tables, String[] display)
	{
		List<JsonNode> rows = fetch("sys_dictionary", "nameIN" + tables + "^elementISNOTEMPTY",
				"name,element,column_label,internal_type,internal_type.scalar_type,max_length,mandatory,read_only,reference,choice,display,sys_id");

		Map<String, AttributeDefinition> fields = new LinkedHashMap<>();
		Map<String, Integer> level = new LinkedHashMap<>();
		int displayLevel = Integer.MAX_VALUE;

		for (JsonNode row : rows)
		{
			String element = Json.text(row, "element");
			int depth = hierarchy.indexOf(Json.text(row, "name"));
			if (element == null || depth < 0) continue;

			// the display field of the nearest table wins (verified on a PDI: task.number, inherited by incident)
			if ("true".equals(Json.text(row, "display")) && depth < displayLevel)
			{
				display[0] = element;
				displayLevel = depth;
			}

			// the definition of the nearest table (child) wins
			if (level.containsKey(element) && level.get(element) <= depth) continue;
			level.put(element, depth);

			String nativeType = Json.text(row, "internal_type");
			AttributeType type = types.map(nativeType, Json.text(row, "internal_type.scalar_type"));
			int choice = parseInt(Json.text(row, "choice"), 0);

			fields.put(element, new AttributeDefinition(Json.text(row, "sys_id"), element,
					Json.text(row, "column_label"), type, nativeType, positive(Json.text(row, "max_length")),
					"true".equals(Json.text(row, "read_only")), "true".equals(Json.text(row, "mandatory")),
					emptyToNull(Json.text(row, "reference")),
					choice > 0 && choice < CHOICE_MODES.length ? new EnumSpec(CHOICE_MODES[choice], List.of()) : null));
		}

		return fields;
	}

	private void applyOverrides(List<String> hierarchy, String tables, Map<String, AttributeDefinition> fields)
	{
		List<JsonNode> rows = fetch("sys_dictionary_override", "nameIN" + tables,
				"name,element,mandatory_override,mandatory,read_only_override,read_only");

		// apply from the root down to the table itself, so the nearest override wins
		rows.sort((a, b) -> hierarchy.indexOf(Json.text(b, "name")) - hierarchy.indexOf(Json.text(a, "name")));

		for (JsonNode row : rows)
		{
			AttributeDefinition definition = fields.get(Json.text(row, "element"));
			if (definition == null) continue;

			boolean mandatory = "true".equals(Json.text(row, "mandatory_override")) ? "true".equals(Json.text(row, "mandatory")) : definition.mandatory();
			boolean readOnly = "true".equals(Json.text(row, "read_only_override")) ? "true".equals(Json.text(row, "read_only")) : definition.readOnly();

			fields.put(definition.name(), new AttributeDefinition(definition.id(), definition.name(), definition.label(),
					definition.type(), definition.nativeType(), definition.size(), readOnly, mandatory,
					definition.referenceTarget(), definition.options()));
		}
	}

	private void applyChoices(List<String> hierarchy, String tables, Map<String, AttributeDefinition> fields)
	{
		List<JsonNode> rows = fetch("sys_choice", "nameIN" + tables + "^inactive=false^language=" + settings.language()
				+ "^ORDERBYelement^ORDERBYsequence", "name,element,value,label,sequence,dependent_value");

		Map<String, Integer> level = new LinkedHashMap<>();
		Map<String, List<EnumOption>> choices = new LinkedHashMap<>();

		for (JsonNode row : rows)
		{
			String element = Json.text(row, "element");
			int depth = hierarchy.indexOf(Json.text(row, "name"));
			if (element == null || depth < 0 || !fields.containsKey(element)) continue;

			Integer known = level.get(element);
			if (known != null && known < depth) continue;
			if (known == null || depth < known)
			{
				// a list of a nearer table replaces the list of the parent entirely
				level.put(element, depth);
				choices.put(element, new ArrayList<>());
			}

			choices.get(element).add(new EnumOption(Json.text(row, "value") != null ? Json.text(row, "value") : "",
					Json.text(row, "label"), parseInt(Json.text(row, "sequence"), 0), emptyToNull(Json.text(row, "dependent_value"))));
		}

		choices.forEach((element, options) -> {
			AttributeDefinition definition = fields.get(element);
			EnumMode mode = definition.options() != null ? definition.options().mode() : EnumMode.DROPDOWN_WITH_NONE;

			fields.put(element, new AttributeDefinition(definition.id(), definition.name(), definition.label(),
					definition.type(), definition.nativeType(), definition.size(), definition.readOnly(),
					definition.mandatory(), definition.referenceTarget(), new EnumSpec(mode, options)));
		});
	}

	private List<JsonNode> fetch(String table, String query, String fields)
	{
		List<JsonNode> rows = new ArrayList<>();

		for (int offset = 0; ; offset += PAGE)
		{
			HttpResult result = transport.execute(transport.call("GET", "/api/now/table/" + table)
					.query("sysparm_query", query)
					.query("sysparm_fields", fields)
					.query("sysparm_exclude_reference_link", true)
					.query("sysparm_limit", PAGE)
					.query("sysparm_offset", offset)
					.query("sysparm_no_count", true)
					.context("describe", table)
					.build());

			JsonNode page = result.json().path("result");
			page.forEach(rows::add);
			if (page.size() < PAGE) return rows;
		}
	}

	private static int parseInt(String text, int fallback)
	{
		try
		{
			return text != null && !text.isBlank() ? Integer.parseInt(text.trim()) : fallback;
		}
		catch (NumberFormatException e)
		{
			return fallback;
		}
	}

	private static Integer positive(String text)
	{
		int value = parseInt(text, 0);
		return value > 0 ? value : null;
	}

	private static String emptyToNull(String value)
	{
		return value == null || value.isEmpty() ? null : value;
	}
}
