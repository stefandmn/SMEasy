package org.smeasy.core.api.config;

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

import org.smeasy.core.api.schema.AttributeDefinition;
import org.smeasy.core.api.schema.ItemType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Keys of the items of a connector ({@link org.smeasy.core.api.model.CoreItem#getDisplayKey()},
 * {@link org.smeasy.core.api.model.CoreItem#getLinkedKeys()}), read from {@link ConnectorConfig#extra()}:
 * <ul>
 * 	<li><code>keys.display</code>: <code>auto</code> (the rule of the adapter), <code>none</code>, or candidate
 * 	fields in order (names or AR field ids), e.g. <code>Incident Number, Change ID</code>: the first field of the item
 * 	type wins;</li>
 * 	<li><code>keys.display.&lt;item&gt;</code>: the display field of one item type (an exception to the rule);</li>
 * 	<li><code>keys.linked</code>: <code>name:field</code> pairs, e.g. <code>instance:179, record:379</code>, or
 * 	<code>none</code>.</li>
 * </ul>
 * Without these settings keys are read only for queries with {@link org.smeasy.core.api.query.ItemQuery#withKeys()},
 * with the defaults of the adapter; with them, keys are read for every item.
 *
 * @param display        <code>auto</code>, <code>none</code> or candidate fields; <code>null</code> when not configured
 * @param displayPerItem display field per item type
 * @param linked         linked key fields by key name; <code>null</code> when not configured
 */
public record KeyConfig(String display, Map<String, String> displayPerItem, Map<String, String> linked)
{
	/**
	 * Validates the components and copies the maps.
	 *
	 * @param display        display setting
	 * @param displayPerItem display field per item type
	 * @param linked         linked key fields by key name
	 */
	public KeyConfig
	{
		displayPerItem = displayPerItem != null ? Collections.unmodifiableMap(new LinkedHashMap<>(displayPerItem)) : Collections.<String, String>emptyMap();
		linked = linked != null ? Collections.unmodifiableMap(new LinkedHashMap<>(linked)) : null;
	}

	/**
	 * Read the key settings of a connector.
	 *
	 * @param config connector configuration
	 * @return key settings
	 */
	public static KeyConfig from(ConnectorConfig config)
	{
		Map<String, String> extra = config.extra();
		Map<String, String> perItem = new LinkedHashMap<>();
		for (Map.Entry<String, String> entry : extra.entrySet())
		{
			if (entry.getKey().startsWith("keys.display.")) perItem.put(entry.getKey().substring("keys.display.".length()), entry.getValue().trim());
		}

		Map<String, String> linked = null;
		String pairs = extra.get("keys.linked");
		if (pairs != null)
		{
			linked = new LinkedHashMap<>();
			if (!pairs.trim().equalsIgnoreCase("none"))
			{
				for (String pair : pairs.split(","))
				{
					int colon = pair.indexOf(':');
					if (colon > 0) linked.put(pair.substring(0, colon).trim(), pair.substring(colon + 1).trim());
				}
			}
		}

		String display = extra.get("keys.display");
		return new KeyConfig(display != null ? display.trim() : null, perItem, linked);
	}

	/**
	 * Tell whether keys are configured, so read for every item.
	 *
	 * @return <code>true</code> if <code>keys.display</code>, <code>keys.display.*</code> or <code>keys.linked</code>
	 *         is set
	 */
	public boolean configured()
	{
		return display != null || !displayPerItem.isEmpty() || linked != null;
	}

	/**
	 * Resolve the keys of an item type.
	 *
	 * @param type           item type
	 * @param defaultDisplay display field chosen by the adapter, <code>null</code> if none
	 * @param defaultLinked  linked key fields of the adapter by key name (names or AR field ids)
	 * @return attributes of the keys
	 */
	public Keys resolve(ItemType type, String defaultDisplay, Map<String, String> defaultLinked)
	{
		String display = null;
		String override = displayPerItem.get(type.name());
		if (override != null) display = attribute(type, override);
		else if (this.display == null || this.display.equalsIgnoreCase("auto")) display = defaultDisplay != null ? attribute(type, defaultDisplay) : null;
		else if (!this.display.equalsIgnoreCase("none"))
		{
			for (String candidate : this.display.split(","))
			{
				display = attribute(type, candidate.trim());
				if (display != null) break;
			}
		}

		Map<String, String> linked = new LinkedHashMap<>();
		Map<String, String> fields = this.linked != null ? this.linked : defaultLinked;
		if (fields != null)
		{
			for (Map.Entry<String, String> key : fields.entrySet())
			{
				String attribute = attribute(type, key.getValue());
				if (attribute != null) linked.put(key.getKey(), attribute);
			}
		}

		return new Keys(display, linked);
	}

	/**
	 * Find an attribute of an item type by name or by native id (AR field id).
	 *
	 * @param type  item type
	 * @param field name or id
	 * @return attribute name, <code>null</code> if the type has no such attribute
	 */
	static String attribute(ItemType type, String field)
	{
		if (field == null || field.isEmpty()) return null;
		for (AttributeDefinition definition : type.attributes())
		{
			if (definition.name().equals(field)) return definition.name();
		}
		for (AttributeDefinition definition : type.attributes())
		{
			if (field.equals(definition.id())) return definition.name();
		}
		return null;
	}

	/**
	 * Keys of an item type: the attributes holding them.
	 *
	 * @param display attribute of the display key, <code>null</code> for none
	 * @param linked  attribute per linked key name
	 */
	public record Keys(String display, Map<String, String> linked)
	{
		/**
		 * Validates the components and copies the map.
		 *
		 * @param display attribute of the display key
		 * @param linked  attribute per linked key name
		 */
		public Keys
		{
			linked = linked != null ? Collections.unmodifiableMap(new LinkedHashMap<>(linked)) : Collections.<String, String>emptyMap();
		}

		/**
		 * Get the attributes to read for the keys.
		 *
		 * @return attribute names
		 */
		public List<String> attributes()
		{
			List<String> attributes = new ArrayList<>();
			if (display != null) attributes.add(display);
			for (String attribute : linked.values())
			{
				if (!attributes.contains(attribute)) attributes.add(attribute);
			}
			return attributes;
		}
	}
}
