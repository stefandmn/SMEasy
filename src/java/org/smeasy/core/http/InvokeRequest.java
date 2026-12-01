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

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Request to a custom API of the platform (e.g. a ServiceNow Scripted REST API), sent by
 * {@link HttpConnector#invoke(InvokeRequest)} over the connector transport and authentication.
 * <p>
 * The body is neutral (bytes and content type), so JSON, XML or binary content can be sent; {@link #postJson} and
 * {@link #withJson(Object)} serialize JSON with Jackson. Instances are immutable.
 *
 * @param method      HTTP method
 * @param path        path relative to the instance URL, e.g. <code>/api/x_cif/queue/claim</code>
 * @param query       query parameters
 * @param headers     extra headers
 * @param body        body, <code>null</code> for none
 * @param contentType content type of the body
 */
public record InvokeRequest(String method, String path, Map<String, String> query, Map<String, String> headers,
							byte[] body, String contentType)
{
	/** JSON content type. */
	public static final String JSON = "application/json";

	/**
	 * Validates the components and makes defensive copies.
	 *
	 * @param method      HTTP method
	 * @param path        path relative to the instance URL
	 * @param query       query parameters
	 * @param headers     extra headers
	 * @param body        body, <code>null</code> for none
	 * @param contentType content type of the body
	 */
	public InvokeRequest
	{
		method = Objects.requireNonNull(method, "method").toUpperCase(Locale.ROOT);
		Objects.requireNonNull(path, "path");
		query = query != null ? Map.copyOf(query) : Map.of();
		headers = headers != null ? Map.copyOf(headers) : Map.of();
		body = body != null ? body.clone() : null;
	}

	/**
	 * Create a request without body.
	 *
	 * @param method HTTP method
	 * @param path   path relative to the instance URL
	 * @return new request
	 */
	public static InvokeRequest of(String method, String path)
	{
		return new InvokeRequest(method, path, null, null, null, null);
	}

	/**
	 * Create a GET request.
	 *
	 * @param path path relative to the instance URL
	 * @return new request
	 */
	public static InvokeRequest get(String path)
	{
		return of("GET", path);
	}

	/**
	 * Create a POST request with a JSON body.
	 *
	 * @param path path relative to the instance URL
	 * @param body body: a JSON text (<code>String</code>), a Jackson node or any object serializable by Jackson
	 * @return new request
	 */
	public static InvokeRequest postJson(String path, Object body)
	{
		return of("POST", path).withJson(body);
	}

	/**
	 * Add a query parameter.
	 *
	 * @param name  parameter name
	 * @param value parameter value
	 * @return new request
	 */
	public InvokeRequest withQuery(String name, String value)
	{
		Map<String, String> copy = new LinkedHashMap<>(query);
		copy.put(name, value);
		return new InvokeRequest(method, path, copy, headers, body, contentType);
	}

	/**
	 * Add a header.
	 *
	 * @param name  header name
	 * @param value header value
	 * @return new request
	 */
	public InvokeRequest withHeader(String name, String value)
	{
		Map<String, String> copy = new LinkedHashMap<>(headers);
		copy.put(name, value);
		return new InvokeRequest(method, path, query, copy, body, contentType);
	}

	/**
	 * Set the body.
	 *
	 * @param body        body bytes
	 * @param contentType content type
	 * @return new request
	 */
	public InvokeRequest withBody(byte[] body, String contentType)
	{
		return new InvokeRequest(method, path, query, headers, body, contentType);
	}

	/**
	 * Set a JSON body.
	 *
	 * @param body a JSON text (<code>String</code>), a Jackson node or any object serializable by Jackson
	 * @return new request
	 */
	public InvokeRequest withJson(Object body)
	{
		byte[] bytes = body instanceof String ? ((String) body).getBytes(StandardCharsets.UTF_8) : Json.write(body);
		return withBody(bytes, JSON);
	}

	/**
	 * Get a copy of the body.
	 *
	 * @return body bytes, <code>null</code> for none
	 */
	@Override
	public byte[] body()
	{
		return body != null ? body.clone() : null;
	}

	/**
	 * Get the body as UTF-8 text.
	 *
	 * @return body text, <code>null</code> for none
	 */
	public String bodyAsString()
	{
		return body != null ? new String(body, StandardCharsets.UTF_8) : null;
	}

	/**
	 * Compare with another request.
	 *
	 * @param other other object
	 * @return <code>true</code> if equal
	 */
	@Override
	public boolean equals(Object other)
	{
		if (!(other instanceof InvokeRequest)) return false;

		InvokeRequest request = (InvokeRequest) other;
		return method.equals(request.method) && path.equals(request.path)
				&& query.equals(request.query) && headers.equals(request.headers) && Arrays.equals(body, request.body)
				&& Objects.equals(contentType, request.contentType);
	}

	/**
	 * Get the hash code.
	 *
	 * @return hash code
	 */
	@Override
	public int hashCode()
	{
		return Objects.hash(method, path, query, headers, Arrays.hashCode(body), contentType);
	}

	/**
	 * Get a textual representation of the request, without the body content.
	 *
	 * @return request description
	 */
	@Override
	public String toString()
	{
		return "InvokeRequest[" + method + " " + path + ", query=" + query + ", headers=" + headers.keySet()
				+ ", body=" + (body != null ? body.length + " bytes" : "none") + ", contentType=" + contentType + "]";
	}
}
