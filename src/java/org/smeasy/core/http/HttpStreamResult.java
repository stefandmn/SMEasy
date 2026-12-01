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

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Successful response of an HTTP call whose body is streamed (e.g. attachment download). The caller must close it.
 *
 * @param status  HTTP status code
 * @param headers response headers
 * @param body    body stream
 */
public record HttpStreamResult(int status, Map<String, List<String>> headers, InputStream body) implements Closeable
{
	/**
	 * Validates the components and applies defaults.
	 *
	 * @param status  HTTP status code
	 * @param headers response headers
	 * @param body    body stream
	 */
	public HttpStreamResult
	{
		headers = headers != null ? Map.copyOf(headers) : Map.of();
		body = body != null ? body : InputStream.nullInputStream();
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
	 * Get the content length announced by the server.
	 *
	 * @return length in bytes, <code>-1</code> if unknown
	 */
	public long contentLength()
	{
		return header("Content-Length").map(Long::parseLong).orElse(-1L);
	}

	/**
	 * Close the body stream.
	 *
	 * @throws IOException if the stream cannot be closed
	 */
	@Override
	public void close() throws IOException
	{
		body.close();
	}
}
