package org.smeasy.core.http;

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

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import org.smeasy.core.api.exception.ServerException;

import java.io.IOException;

/**
 * Shared JSON support, based on Jackson. The mapper is thread-safe and must not be reconfigured by callers.
 * In future might be other implementation as well but the logic of supporting multiple providers is not implemented yet
 */
public final class Json
{
	private static final ObjectMapper MAPPER = new ObjectMapper()
			.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
			.configure(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS, true);

	private Json()
	{
        //nothing to do
	}

	/**
	 * Get the shared object mapper.
	 *
	 * @return object mapper
	 */
	public static ObjectMapper mapper()
	{
		return MAPPER;
	}

	/**
	 * Parse a JSON document.
	 *
	 * @param data UTF-8 JSON document
	 * @return parsed document; a missing node for empty data
	 * @throws ServerException if the data is not valid JSON
	 */
	public static JsonNode parse(byte[] data)
	{
		if (data == null || data.length == 0) return MissingNode.getInstance();

		try
		{
			return MAPPER.readTree(data);
		}
		catch (IOException e)
		{
			throw new ServerException("Invalid JSON response: " + e.getMessage(), null, e);
		}
	}

	/**
	 * Parse a JSON document.
	 *
	 * @param text JSON document
	 * @return parsed document; a missing node for empty text
	 * @throws ServerException if the text is not valid JSON
	 */
	public static JsonNode parse(String text)
	{
		return parse(text != null ? text.getBytes(java.nio.charset.StandardCharsets.UTF_8) : null);
	}

	/**
	 * Serialize a value to JSON.
	 *
	 * @param value value (e.g. a <code>JsonNode</code>, a map or a record)
	 * @return UTF-8 JSON document
	 * @throws IllegalArgumentException if the value cannot be serialized
	 */
	public static byte[] write(Object value)
	{
		try
		{
			return MAPPER.writeValueAsBytes(value);
		}
		catch (JsonProcessingException e)
		{
			throw new IllegalArgumentException("Value cannot be serialized to JSON: " + e.getOriginalMessage(), e);
		}
	}

	/**
	 * Get a text field of a JSON object.
	 *
	 * @param node  JSON object
	 * @param field field name
	 * @return text value, <code>null</code> if missing or JSON null
	 */
	public static String text(JsonNode node, String field)
	{
		JsonNode value = node != null ? node.get(field) : null;
		return value != null && !value.isNull() && !value.isMissingNode() ? value.asText() : null;
	}
}
