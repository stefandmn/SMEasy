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

import com.fasterxml.jackson.databind.JsonNode;
import org.smeasy.core.api.model.Attribute;
import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.model.Currency;
import org.smeasy.core.api.schema.ItemType;
import org.smeasy.core.http.Json;

import java.math.BigDecimal;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Converts Table API records (JSON) into items.
 * <p>
 * Field values come in three shapes: a plain string (raw mode), <code>{link, value}</code> for references when
 * links are not excluded, and <code>{value, display_value}</code> with <code>sysparm_display_value=all</code>.
 * <p>
 * Currency fields carry their code only with <code>sysparm_display_value=all</code>, in
 * <code>currency_display_value</code> (<code>"USD;1799.99"</code>); they are then loaded as {@link Currency}
 * (raw value unchanged: {@link CoreItem#getRaw} still gives the amount). In raw mode the currency is unknown.
 */
public final class ServiceNowRecords
{
	/** System fields, mapped to typed members of {@link CoreItem} and never exposed as attributes. */
	public static final Set<String> SYSTEM_FIELDS = Set.of("sys_id", "sys_created_on", "sys_created_by",
			"sys_updated_on", "sys_updated_by", "sys_mod_count");

	private static final Pattern CURRENCY = Pattern.compile("([A-Za-z]{3});(-?[0-9]+(?:\\.[0-9]+)?)");

	private ServiceNowRecords()
	{
        //nothing hto be done here
	}

	/**
	 * Create an item from a record.
	 *
	 * @param table      table name
	 * @param record     record JSON object
	 * @param type       table description if cached, <code>null</code> otherwise
	 * @return new item, unmodified
	 */
	public static CoreItem toItem(String table, JsonNode record, ItemType type)
	{
		CoreItem item = CoreItem.of(table);
		load(item, record, type);

		return item;
	}

	/**
	 * Load a record into an existing item (e.g. after a write): system fields and returned attributes are
	 * replaced and all modified flags cleared.
	 *
	 * @param item       item
	 * @param record     record JSON object
	 * @param type       table description if cached, <code>null</code> otherwise
	 */
	public static void load(CoreItem item, JsonNode record, ItemType type)
	{
		item.setSystemFields(
				raw(record.get("sys_id")),
				ServiceNowValues.instant("sys_created_on", raw(record.get("sys_created_on"))),
				raw(record.get("sys_created_by")),
				ServiceNowValues.instant("sys_updated_on", raw(record.get("sys_updated_on"))),
				raw(record.get("sys_updated_by")),
				ServiceNowValues.number("sys_mod_count", raw(record.get("sys_mod_count"))),
				emptyToNull(raw(record.get("sys_class_name"))));

		Iterator<Map.Entry<String, JsonNode>> fields = record.fields();
		while (fields.hasNext())
		{
			Map.Entry<String, JsonNode> field = fields.next();
			String name = field.getKey();
			if (SYSTEM_FIELDS.contains(name)) continue;

			Attribute attribute = item.getAttribute(name);
			if (attribute == null)
			{
				attribute = new Attribute(name, type != null ? type.attribute(name) : null);
				item.setAttribute(attribute);
			}

			Currency currency = currency(field.getValue());
			attribute.load(currency != null ? currency : raw(field.getValue()), display(field.getValue()));
		}

		item.markClean();
	}

	/**
	 * Get the raw value of a field.
	 *
	 * @param value field JSON value
	 * @return raw value, <code>null</code> for JSON null or missing
	 */
	public static String raw(JsonNode value)
	{
		if (value == null || value.isNull() || value.isMissingNode()) return null;
		if (value.isObject()) return Json.text(value, "value");

		return value.asText();
	}

	/**
	 * Get the amount and currency of a currency field returned with <code>sysparm_display_value=all</code>.
	 *
	 * @param value field JSON value
	 * @return currency value, <code>null</code> if the value carries no valid <code>currency_display_value</code>
	 */
	static Currency currency(JsonNode value)
	{
		String currency = value != null && value.isObject() ? Json.text(value, "currency_display_value") : null;
		if (currency == null) return null;

		Matcher matcher = CURRENCY.matcher(currency.trim());
		if (!matcher.matches()) return null;

		String raw = raw(value);
		BigDecimal amount = new BigDecimal(raw != null && !raw.isEmpty() ? raw.trim() : matcher.group(2));

		return new Currency(amount, matcher.group(1).toUpperCase(Locale.ROOT));
	}

	private static String display(JsonNode value)
	{
		return value != null && value.isObject() ? Json.text(value, "display_value") : null;
	}

	private static String emptyToNull(String value)
	{
		return value == null || value.isEmpty() ? null : value;
	}
}
