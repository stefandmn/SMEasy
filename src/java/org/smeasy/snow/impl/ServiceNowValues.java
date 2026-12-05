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

import org.smeasy.core.api.exception.ConversionException;
import org.smeasy.core.api.model.Attribute;
import org.smeasy.core.api.model.Currency;
import org.smeasy.core.api.schema.AttributeType;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Raw value formats of ServiceNow (<code>sysparm_display_value=false</code>): all values are strings, date/time
 * values are UTC <code>yyyy-MM-dd HH:mm:ss</code>. Decoding of attribute values is lazy and done by the model;
 * this class encodes values for writes and queries and decodes the system fields.
 * <p>
 * To verify on a PDI: duration (<code>glide_duration</code>) and currency formats.
 */
public final class ServiceNowValues
{
	/** Raw date-time format, UTC. */
	public static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC);

	private ServiceNowValues()
	{
        //nothing hto be done here
	}

	/**
	 * Encode the value of an attribute to the raw format: as {@link #encode(Object)}, and a text in ISO 8601 with a
	 * zone (<code>2026-11-02T03:04:05Z</code>, <code>...+02:00</code>, e.g. a date of another platform written by a
	 * template) for a date-time attribute is turned into <code>yyyy-MM-dd HH:mm:ss</code> UTC, which ServiceNow
	 * expects (it would keep the date only).
	 *
	 * @param attribute attribute
	 * @return raw value
	 */
	public static String encode(Attribute attribute)
	{
		Object value = attribute.getValue();
		if (value instanceof String && attribute.getType() == AttributeType.DATETIME && ((String) value).indexOf('T') == 10)
		{
			try
			{
				return DATE_TIME.format(java.time.OffsetDateTime.parse((String) value).toInstant());
			}
			catch (DateTimeParseException e)
			{
				// not an ISO date-time with a zone: sent as it is
			}
		}
		return encode(value);
	}

	/**
	 * Encode a value to the raw format. <code>null</code> is encoded as an empty string (clears the field).
	 *
	 * @param value value
	 * @return raw value
	 */
	public static String encode(Object value)
	{
		if (value == null) return "";
		if (value instanceof String) return (String) value;
		if (value instanceof Instant) return DATE_TIME.format((Instant) value);
		if (value instanceof LocalDateTime) return DATE_TIME.format(((LocalDateTime) value).toInstant(ZoneOffset.UTC));
		if (value instanceof LocalDate) return value.toString();
		if (value instanceof LocalTime) return "1970-01-01 " + ((LocalTime) value).withNano(0);
		if (value instanceof Duration) return DATE_TIME.format(Instant.EPOCH.plus((Duration) value));
		if (value instanceof BigDecimal) return ((BigDecimal) value).toPlainString();
		if (value instanceof Currency) return ((Currency) value).amount() != null ? ((Currency) value).amount().toPlainString() : "";
		if (value instanceof Enum) return ((Enum<?>) value).name();
		if (value instanceof Collection)
		{
			List<String> parts = new ArrayList<>();
			for (Object element : (Collection<?>) value) parts.add(encode(element));

			return String.join(",", parts);
		}

		return value.toString();
	}

	/**
	 * Decode a raw date-time.
	 *
	 * @param field field name, for error reporting
	 * @param raw   raw value
	 * @return instant, <code>null</code> for empty values
	 * @throws ConversionException if the value is invalid
	 */
	public static Instant instant(String field, String raw)
	{
		if (raw == null || raw.isEmpty()) return null;

		try
		{
			return LocalDateTime.parse(raw, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")).toInstant(ZoneOffset.UTC);
		}
		catch (DateTimeParseException e)
		{
			throw new ConversionException("Invalid ServiceNow date-time in field '" + field + "'", field, Instant.class, raw, e);
		}
	}

	/**
	 * Decode a raw integer.
	 *
	 * @param field field name, for error reporting
	 * @param raw   raw value
	 * @return number, <code>null</code> for empty values
	 * @throws ConversionException if the value is invalid
	 */
	public static Long number(String field, String raw)
	{
		if (raw == null || raw.isEmpty()) return null;

		try
		{
			return Long.parseLong(raw.trim());
		}
		catch (NumberFormatException e)
		{
			throw new ConversionException("Invalid ServiceNow integer in field '" + field + "'", field, Long.class, raw, e);
		}
	}
}
