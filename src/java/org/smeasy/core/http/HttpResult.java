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

import com.fasterxml.jackson.databind.JsonNode;
import org.smeasy.core.api.exception.ServerException;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Response of an HTTP call, with the body fully read.
 *
 * @param status  HTTP status code
 * @param headers response headers
 * @param body    response body, empty array if none
 */
public record HttpResult(int status, Map<String, List<String>> headers, byte[] body)
{
	/**
	 * Validates the components and applies defaults.
	 *
	 * @param status  HTTP status code
	 * @param headers response headers
	 * @param body    response body, empty array if none
	 */
	public HttpResult
	{
		headers = headers != null ? Map.copyOf(headers) : Map.of();
		body = body != null ? body : new byte[0];
	}

	/**
	 * Check if the status is successful (2xx).
	 *
	 * @return <code>true</code> for a 2xx status
	 */
	public boolean isSuccess()
	{
		return status >= 200 && status < 300;
	}

	/**
	 * Get the first value of a header, ignoring the case of its name.
	 *
	 * @param name header name
	 * @return header value, if present
	 */
	public Optional<String> header(String name)
	{
		return Headers.first(headers, name);
	}

	/**
	 * Get the content type of the body.
	 *
	 * @return content type, <code>null</code> if not given
	 */
	public String contentType()
	{
		return header("Content-Type").orElse(null);
	}

	/**
	 * Get the body as UTF-8 text.
	 *
	 * @return body text, empty if none
	 */
	public String bodyAsString()
	{
		return new String(body, StandardCharsets.UTF_8);
	}

	/**
	 * Parse the body as JSON.
	 *
	 * @return JSON document; a missing node for an empty body
	 * @throws ServerException if the body is not valid JSON
	 */
	public JsonNode json()
	{
		return Json.parse(body);
	}

	/**
	 * Get a textual representation, without the body content.
	 *
	 * @return description
	 */
	@Override
	public String toString()
	{
		return "HttpResult[" + status + ", " + body.length + " bytes]";
	}
}
