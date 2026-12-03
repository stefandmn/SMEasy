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

import org.smeasy.core.api.model.AttachmentContent;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Body of an HTTP request. A body is <i>repeatable</i> when it can be sent more than once; only requests with
 * a repeatable body (or without body) are retried.
 */
public final class HttpBody
{
	/** Content type of JSON documents. */
	public static final String JSON = "application/json";

	/** Content type of HTML forms. */
	public static final String FORM = "application/x-www-form-urlencoded";

	private final String contentType;
	private final long length;
	private final boolean repeatable;
	private final StreamSource source;

	/**
	 * Source of the body content.
	 */
	@FunctionalInterface
	private interface StreamSource
	{
		InputStream open() throws IOException;
	}

	private HttpBody(String contentType, long length, boolean repeatable, StreamSource source)
	{
		this.contentType = contentType;
		this.length = length;
		this.repeatable = repeatable;
		this.source = source;
	}

	/**
	 * Create a body from bytes. The array is not copied.
	 *
	 * @param data        content
	 * @param contentType content type
	 * @return repeatable body
	 */
	public static HttpBody ofBytes(byte[] data, String contentType)
	{
		Objects.requireNonNull(data, "data");
		return new HttpBody(contentType, data.length, true, () -> new java.io.ByteArrayInputStream(data));
	}

	/**
	 * Create a JSON body.
	 *
	 * @param json JSON document
	 * @return repeatable body
	 */
	public static HttpBody ofJson(String json)
	{
		return ofBytes(json.getBytes(StandardCharsets.UTF_8), JSON);
	}

	/**
	 * Create a JSON body from an object (e.g. a Jackson <code>JsonNode</code>), serialized with {@link Json}.
	 *
	 * @param value value to serialize
	 * @return repeatable body
	 */
	public static HttpBody ofJsonValue(Object value)
	{
		return ofBytes(Json.write(value), JSON);
	}

	/**
	 * Create a form-urlencoded body.
	 *
	 * @param fields form fields, in order; <code>null</code> values are skipped
	 * @return repeatable body
	 */
	public static HttpBody ofForm(Map<String, String> fields)
	{
		String form = fields.entrySet().stream()
				.filter(entry -> entry.getValue() != null)
				.map(entry -> URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
				.collect(Collectors.joining("&"));

		return ofBytes(form.getBytes(StandardCharsets.UTF_8), FORM);
	}

	/**
	 * Create a body streaming an attachment content. The body is repeatable only if the content is.
	 *
	 * @param content     attachment content
	 * @param contentType content type, <code>null</code> to use the one of the content
	 * @return body
	 */
	public static HttpBody ofContent(AttachmentContent content, String contentType)
	{
		Objects.requireNonNull(content, "content");
		return new HttpBody(contentType != null ? contentType : content.contentType(), content.length(), content.isRepeatable(), content::openStream);
	}

	/**
	 * Get the content type.
	 *
	 * @return content type, <code>null</code> if unknown
	 */
	public String contentType()
	{
		return contentType;
	}

	/**
	 * Get the content length.
	 *
	 * @return length in bytes, <code>-1</code> if unknown (chunked transfer)
	 */
	public long length()
	{
		return length;
	}

	/**
	 * Check if the body can be sent more than once.
	 *
	 * @return <code>true</code> if repeatable
	 */
	public boolean isRepeatable()
	{
		return repeatable;
	}

	/**
	 * Read the start of the content, for the logs: only a repeatable body is read (a stream is never consumed).
	 *
	 * @param max bytes to read at most
	 * @return start of the content, <code>null</code> if the body is not repeatable or cannot be read
	 */
	byte[] peek(int max)
	{
		if (!repeatable) return null;

		try (InputStream in = source.open())
		{
			return in.readNBytes(max);
		}
		catch (IOException | UncheckedIOException e)
		{
			return null;
		}
	}

	/**
	 * Create the JDK body publisher. <code>Content-Length</code> is sent when the length is known.
	 *
	 * @return body publisher
	 */
	HttpRequest.BodyPublisher publisher()
	{
		HttpRequest.BodyPublisher stream = HttpRequest.BodyPublishers.ofInputStream(() -> {
			try
			{
				return source.open();
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
		});

		return length >= 0 ? HttpRequest.BodyPublishers.fromPublisher(stream, length) : stream;
	}
}
