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

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Response of a custom API call ({@link HttpConnector#invoke(InvokeRequest)}), whatever its HTTP status.
 *
 * @param status      HTTP status
 * @param headers     response headers
 * @param body        body, <code>null</code> if empty
 * @param contentType content type of the body
 */
public record InvokeResponse(int status, Map<String, List<String>> headers, byte[] body, String contentType)
{
	/**
	 * Makes defensive copies.
	 *
	 * @param status      HTTP status
	 * @param headers     response headers
	 * @param body        body, <code>null</code> if empty
	 * @param contentType content type of the body
	 */
	public InvokeResponse
	{
		headers = headers != null ? Map.copyOf(headers) : Map.of();
		body = body != null ? body.clone() : null;
	}

	/**
	 * Check if the status is 2xx.
	 *
	 * @return <code>true</code> on success
	 */
	public boolean isSuccess()
	{
		return status >= 200 && status < 300;
	}

	/**
	 * Get the first value of a header, case-insensitive.
	 *
	 * @param name header name
	 * @return header value
	 */
	public Optional<String> header(String name)
	{
		return headers.entrySet().stream()
				.filter(entry -> entry.getKey().equalsIgnoreCase(name) && !entry.getValue().isEmpty())
				.map(entry -> entry.getValue().get(0))
				.findFirst();
	}

	/**
	 * Get a copy of the body.
	 *
	 * @return body bytes, <code>null</code> if empty
	 */
	@Override
	public byte[] body()
	{
		return body != null ? body.clone() : null;
	}

	/**
	 * Get the body as UTF-8 text.
	 *
	 * @return body text, <code>null</code> if empty
	 */
	public String bodyAsString()
	{
		return body != null ? new String(body, StandardCharsets.UTF_8) : null;
	}

	/**
	 * Parse the body as JSON.
	 *
	 * @return JSON tree, a missing node if the body is empty
	 */
	public JsonNode json()
	{
		return Json.parse(body);
	}

	/**
	 * Compare with another response.
	 *
	 * @param other other object
	 * @return <code>true</code> if equal
	 */
	@Override
	public boolean equals(Object other)
	{
		if (!(other instanceof InvokeResponse)) return false;

		InvokeResponse response = (InvokeResponse) other;
		return status == response.status && headers.equals(response.headers)
				&& Arrays.equals(body, response.body) && Objects.equals(contentType, response.contentType);
	}

	/**
	 * Get the hash code.
	 *
	 * @return hash code
	 */
	@Override
	public int hashCode()
	{
		return Objects.hash(status, headers, Arrays.hashCode(body), contentType);
	}

	/**
	 * Get a textual representation of the response, without the body content.
	 *
	 * @return response description
	 */
	@Override
	public String toString()
	{
		return "InvokeResponse[" + status + ", body=" + (body != null ? body.length + " bytes" : "none")
				+ ", contentType=" + contentType + "]";
	}
}
