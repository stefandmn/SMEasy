package org.smeasy.helix.impl;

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
import org.smeasy.core.api.schema.AttributeDefinition.EnumMode;
import org.smeasy.core.api.schema.AttributeDefinition.EnumOption;
import org.smeasy.core.api.schema.AttributeDefinition.EnumSpec;
import org.smeasy.core.api.schema.AttributeDefinition;
import org.smeasy.core.api.schema.AttributeType;
import org.smeasy.core.api.schema.ItemType;
import org.smeasy.core.http.HttpTransport;
import org.smeasy.core.http.Json;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads the description of a form from the AR REST API (<code>GET /api/arsys/v1.0/fields/{form}</code>): the data
 * fields become attribute definitions named by their field name; the core fields (1 Request ID, 2 Submitter,
 * 3 Create Date, 5 Last Modified By, 6 Modified Date) give the system fields of the items.
 * <p>
 * To verify on a server: the shape of the response (array of fields with <code>id</code>, <code>name</code>,
 * <code>datatype</code>, <code>field_option</code>, <code>limit</code>) and of the selection values in
 * <code>limit</code>; parsing is lenient so that a difference degrades to an attribute without options or size.
 */
public final class HelixFormLoader
{
	private static final Logger log = LoggerFactory.getLogger(HelixFormLoader.class);

	/** Core field: entry id. */
	public static final int REQUEST_ID = 1;

	/** Core field: submitter. */
	public static final int SUBMITTER = 2;

	/** Core field: create date. */
	public static final int CREATE_DATE = 3;

	/** Core field: last modified by. */
	public static final int LAST_MODIFIED_BY = 5;

	/** Core field: modified date. */
	public static final int MODIFIED_DATE = 6;

	private static final int[] SYSTEM_IDS = { REQUEST_ID, SUBMITTER, CREATE_DATE, LAST_MODIFIED_BY, MODIFIED_DATE };

	private static final Map<String, AttributeType> TYPES = new HashMap<>();

	static
	{
		TYPES.put("CHAR", AttributeType.TEXT);
		TYPES.put("DIARY", AttributeType.JOURNAL);
		TYPES.put("ENUM", AttributeType.TEXT);
		TYPES.put("INTEGER", AttributeType.INTEGER);
		TYPES.put("BITMASK", AttributeType.INTEGER);
		TYPES.put("REAL", AttributeType.DECIMAL);
		TYPES.put("DECIMAL", AttributeType.DECIMAL);
		TYPES.put("TIME", AttributeType.DATETIME);
		TYPES.put("DATE", AttributeType.DATE);
		TYPES.put("TIME_OF_DAY", AttributeType.TIME);
		TYPES.put("CURRENCY", AttributeType.CURRENCY);
		TYPES.put("ATTACHMENT", AttributeType.ATTACHMENT);
	}

	/**
	 * Description of a form.
	 *
	 * @param type             item type (data fields only, attachment fields included)
	 * @param fieldNames       field name per core field id
	 * @param attachmentFields names of the attachment fields, in field id order
	 */
	public record FormInfo(ItemType type, Map<Integer, String> fieldNames, List<String> attachmentFields)
	{
		/**
		 * Get the name of a core field.
		 *
		 * @param id field id
		 * @return field name
		 */
		public String field(int id)
		{
			String name = fieldNames.get(id);
			return name != null ? name : DEFAULT_NAMES.get(id);
		}

		/**
		 * Tell whether a field holds a system field of the items.
		 *
		 * @param name field name
		 * @return <code>true</code> for a core field mapped to a system field
		 */
		public boolean isSystem(String name)
		{
			for (int id : SYSTEM_IDS)
			{
				if (field(id).equals(name)) return true;
			}
			return false;
		}
	}

	private static final Map<Integer, String> DEFAULT_NAMES = Map.of(REQUEST_ID, "Request ID", SUBMITTER, "Submitter",
			CREATE_DATE, "Create Date", LAST_MODIFIED_BY, "Last Modified By", MODIFIED_DATE, "Modified Date");

	private final HttpTransport transport;

	/**
	 * Create the loader.
	 *
	 * @param transport authenticated transport
	 */
	public HelixFormLoader(HttpTransport transport)
	{
		this.transport = transport;
	}

	/**
	 * Load the description of a form.
	 *
	 * @param form form name
	 * @return form description
	 * @throws org.smeasy.core.api.exception.ItemTypeNotFoundException if the form does not exist
	 */
	public FormInfo load(String form)
	{
		JsonNode json = transport.execute(transport.call("GET", "/api/arsys/v1.0/fields/" + HelixEntries.segment(form))
				.context("describe", form).build()).json();

		FormInfo info = parse(form, json);
		log.debug("[{}] form {}: {} field(s), {} attachment field(s)", transport.config().name(), form, info.type().attributes().size(),
				info.attachmentFields().size());
		return info;
	}

	/**
	 * Parse the description of a form.
	 *
	 * @param form form name
	 * @param json response of the fields endpoint
	 * @return form description
	 */
	static FormInfo parse(String form, JsonNode json)
	{
		JsonNode fields = json.isArray() ? json : json.has("fields") ? json.get("fields") : json.path("entries");

		List<JsonNode> sorted = new ArrayList<>();
		for (JsonNode field : fields) sorted.add(field);
		sorted.sort((a, b) -> Long.compare(a.path("id").asLong(), b.path("id").asLong()));

		List<AttributeDefinition> attributes = new ArrayList<>();
		Map<Integer, String> names = new HashMap<>();
		List<String> attachments = new ArrayList<>();

		for (JsonNode field : sorted)
		{
			int id = field.path("id").asInt();
			String name = Json.text(field, "name");
			String datatype = datatype(field);
			AttributeType type = datatype != null ? TYPES.get(datatype) : null;
			if (name == null || type == null) continue;

			for (int system : SYSTEM_IDS)
			{
				if (id == system) names.put(id, name);
			}
			if (type == AttributeType.ATTACHMENT) attachments.add(name);

			String option = Json.text(field, "field_option");
			JsonNode limit = field.path("limit");
			int size = limit.path("max_length").asInt(0);

			attributes.add(new AttributeDefinition(String.valueOf(id), name, label(field, name), type, datatype,
					size > 0 ? size : null, "SYSTEM".equals(option) || "DISPLAY".equals(option), "REQUIRED".equals(option),
					null, "ENUM".equals(datatype) ? options(limit) : null));
		}

		return new FormInfo(new ItemType(form, form, Collections.singletonList(form), attributes), Map.copyOf(names),
				Collections.unmodifiableList(attachments));
	}

	private static String datatype(JsonNode field)
	{
		String datatype = Json.text(field, "datatype");
		if (datatype == null) datatype = Json.text(field.path("limit"), "datatype");
		return datatype;
	}

	private static String label(JsonNode field, String name)
	{
		String label = Json.text(field.path("display_properties"), "label");
		return label != null ? label : name;
	}

	private static EnumSpec options(JsonNode limit)
	{
		List<EnumOption> options = new ArrayList<>();
		for (String key : new String[] { "selection_values", "enum_values", "custom_list", "regular_list" })
		{
			JsonNode values = limit.path(key);
			if (!values.isArray()) continue;

			int order = 0;
			for (JsonNode value : values)
			{
				String name = value.isTextual() ? value.asText() : first(value, "name", "itemName", "value");
				if (name == null) continue;

				String number = value.isTextual() ? null : first(value, "id", "itemNumber", "number");
				int position = number != null ? Integer.parseInt(number) : order;
				options.add(new EnumOption(name, name, position, null));
				order++;
			}
			break;
		}

		return new EnumSpec(EnumMode.DROPDOWN_WITH_NONE, options);
	}

	private static String first(JsonNode node, String... fields)
	{
		for (String field : fields)
		{
			String value = Json.text(node, field);
			if (value != null) return value;
		}
		return null;
	}
}
