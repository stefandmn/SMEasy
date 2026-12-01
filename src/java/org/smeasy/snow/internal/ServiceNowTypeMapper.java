package org.smeasy.snow.internal;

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

import org.smeasy.core.api.schema.AttributeType;
import org.smeasy.core.spi.TypeMapper;

import java.util.Map;

/**
 * Maps ServiceNow <code>internal_type</code> (and <code>scalar_type</code> as fallback) to portable types.
 */
public final class ServiceNowTypeMapper implements TypeMapper
{
	private static final Map<String, AttributeType> TYPES = Map.ofEntries(
			Map.entry("string", AttributeType.TEXT), Map.entry("email", AttributeType.TEXT),
			Map.entry("url", AttributeType.TEXT), Map.entry("phone_number_e164", AttributeType.TEXT),
			Map.entry("html", AttributeType.TEXT), Map.entry("script", AttributeType.TEXT),
			Map.entry("script_plain", AttributeType.TEXT), Map.entry("translated_text", AttributeType.TEXT),
			Map.entry("translated_field", AttributeType.TEXT), Map.entry("sys_class_name", AttributeType.TEXT),
			Map.entry("table_name", AttributeType.TEXT), Map.entry("GUID", AttributeType.TEXT),
			Map.entry("integer", AttributeType.INTEGER), Map.entry("longint", AttributeType.INTEGER),
			Map.entry("decimal", AttributeType.DECIMAL), Map.entry("float", AttributeType.DECIMAL),
			Map.entry("boolean", AttributeType.BOOLEAN),
			Map.entry("glide_date", AttributeType.DATE), Map.entry("glide_time", AttributeType.TIME),
			Map.entry("glide_date_time", AttributeType.DATETIME), Map.entry("due_date", AttributeType.DATETIME),
			Map.entry("datetime", AttributeType.DATETIME),
			Map.entry("glide_duration", AttributeType.DURATION), Map.entry("timer", AttributeType.DURATION),
			Map.entry("reference", AttributeType.REFERENCE), Map.entry("glide_list", AttributeType.LIST),
			Map.entry("currency", AttributeType.CURRENCY), Map.entry("price", AttributeType.CURRENCY),
			Map.entry("journal", AttributeType.JOURNAL), Map.entry("journal_input", AttributeType.JOURNAL),
			Map.entry("journal_list", AttributeType.JOURNAL));

	@Override
	public AttributeType map(String nativeType, String scalarType)
	{
		AttributeType type = nativeType != null ? TYPES.get(nativeType) : null;
		if (type == null && scalarType != null) type = TYPES.get(scalarType);

		return type != null ? type : AttributeType.UNKNOWN;
	}
}
