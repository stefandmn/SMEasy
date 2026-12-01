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

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * One HTTP call to execute with {@link HttpTransport}. Instances are immutable and created with
 * {@link #builder(String, URI, String)}.
 *
 * @param method        HTTP method, upper case
 * @param uri           complete URI, including the query string
 * @param headers       request headers
 * @param body          request body, <code>null</code> if none
 * @param timeout       timeout of the call, <code>null</code> for the connector default
 * @param idempotent    <code>true</code> if repeating the call has no additional effect (safe to retry)
 * @param retryEnabled  <code>false</code> to disable automatic retry for this call
 * @param throwOnError  <code>false</code> to return error responses instead of throwing (custom API calls)
 * @param operation     operation name, for error reporting (e.g. <code>create</code>)
 * @param itemType      item type, for error reporting (e.g. <code>incident</code>)
 */
public record HttpCall(String method, URI uri, Map<String, List<String>> headers, HttpBody body, Duration timeout,
					   boolean idempotent, boolean retryEnabled, boolean throwOnError, String operation, String itemType)
{
	private static final Set<String> IDEMPOTENT_METHODS = Set.of("GET", "HEAD", "OPTIONS", "PUT", "PATCH", "DELETE");

	/**
	 * Validates the components and applies defaults.
	 *
	 * @param method       HTTP method, upper case
	 * @param uri          complete URI, including the query string
	 * @param headers      request headers
	 * @param body         request body, <code>null</code> if none
	 * @param timeout      timeout of the call, <code>null</code> for the connector default
	 * @param idempotent   <code>true</code> if repeating the call has no additional effect (safe to retry)
	 * @param retryEnabled <code>false</code> to disable automatic retry for this call
	 * @param throwOnError <code>false</code> to return error responses instead of throwing (custom API calls)
	 * @param operation    operation name, for error reporting (e.g. <code>create</code>)
	 * @param itemType     item type, for error reporting (e.g. <code>incident</code>)
	 */
	public HttpCall
	{
		method = Objects.requireNonNull(method, "method").toUpperCase(Locale.ROOT);
		Objects.requireNonNull(uri, "uri");
		Map<String, List<String>> copy = new LinkedHashMap<>();
		if (headers != null) headers.forEach((name, values) -> copy.put(name, List.copyOf(values)));
		headers = Map.copyOf(copy);
	}

	/**
	 * Check if the call may be retried automatically: retry enabled, idempotent, and body repeatable.
	 *
	 * @return <code>true</code> if the call is safe to repeat
	 */
	public boolean isRetryable()
	{
		return retryEnabled && idempotent && (body == null || body.isRepeatable());
	}

	/**
	 * Start building a call.
	 *
	 * @param method HTTP method
	 * @param base   base URL of the platform
	 * @param path   path relative to the base URL (with or without leading slash), or an absolute URL
	 * @return new builder
	 */
	public static Builder builder(String method, URI base, String path)
	{
		return new Builder(method, base, path);
	}

	/**
	 * Get a textual representation, without query string, header values and body (which may hold secrets).
	 *
	 * @return description
	 */
	@Override
	public String toString()
	{
		return "HttpCall[" + method + " " + uri.getScheme() + "://" + uri.getRawAuthority() + uri.getRawPath() + "]";
	}

	/**
	 * Builder of {@link HttpCall}. By default the call is idempotent for every method except <code>POST</code>,
	 * retry is enabled and error responses are thrown as exceptions.
	 */
	public static final class Builder
	{
		private final String method;
		private final URI base;
		private final String path;
		private final List<String> query = new ArrayList<>();
		private final Map<String, List<String>> headers = new LinkedHashMap<>();
		private HttpBody body;
		private Duration timeout;
		private Boolean idempotent;
		private boolean retryEnabled = true;
		private boolean throwOnError = true;
		private String operation;
		private String itemType;

		private Builder(String method, URI base, String path)
		{
			this.method = Objects.requireNonNull(method, "method").toUpperCase(Locale.ROOT);
			this.base = Objects.requireNonNull(base, "base");
			this.path = path != null ? path : "";
		}

		/**
		 * Add a query parameter; <code>null</code> values are skipped. Names and values are URL-encoded.
		 *
		 * @param name  parameter name
		 * @param value parameter value
		 * @return this builder
		 */
		public Builder query(String name, Object value)
		{
			if (value != null) query.add(encode(name) + "=" + encode(String.valueOf(value)));
			return this;
		}

		/**
		 * Add query parameters; <code>null</code> values are skipped.
		 *
		 * @param parameters parameters
		 * @return this builder
		 */
		public Builder query(Map<String, ?> parameters)
		{
			parameters.forEach(this::query);
			return this;
		}

		/**
		 * Add a header value.
		 *
		 * @param name  header name
		 * @param value header value
		 * @return this builder
		 */
		public Builder header(String name, String value)
		{
			if (value != null) headers.computeIfAbsent(name, key -> new ArrayList<>()).add(value);
			return this;
		}

		/**
		 * Add header values.
		 *
		 * @param values headers
		 * @return this builder
		 */
		public Builder headers(Map<String, String> values)
		{
			values.forEach(this::header);
			return this;
		}

		/**
		 * Set the body.
		 *
		 * @param body request body
		 * @return this builder
		 */
		public Builder body(HttpBody body)
		{
			this.body = body;
			return this;
		}

		/**
		 * Set the timeout of the call.
		 *
		 * @param timeout timeout, <code>null</code> for the connector default
		 * @return this builder
		 */
		public Builder timeout(Duration timeout)
		{
			this.timeout = timeout;
			return this;
		}

		/**
		 * Declare whether the call is idempotent (overrides the default derived from the method).
		 *
		 * @param idempotent <code>true</code> if safe to repeat
		 * @return this builder
		 */
		public Builder idempotent(boolean idempotent)
		{
			this.idempotent = idempotent;
			return this;
		}

		/**
		 * Enable or disable automatic retry.
		 *
		 * @param retryEnabled <code>false</code> to disable retry
		 * @return this builder
		 */
		public Builder retryEnabled(boolean retryEnabled)
		{
			this.retryEnabled = retryEnabled;
			return this;
		}

		/**
		 * Choose whether error responses are thrown as exceptions (default) or returned.
		 *
		 * @param throwOnError <code>false</code> to return error responses
		 * @return this builder
		 */
		public Builder throwOnError(boolean throwOnError)
		{
			this.throwOnError = throwOnError;
			return this;
		}

		/**
		 * Set the operation and item type, for error reporting.
		 *
		 * @param operation operation name
		 * @param itemType  item type, <code>null</code> if not applicable
		 * @return this builder
		 */
		public Builder context(String operation, String itemType)
		{
			this.operation = operation;
			this.itemType = itemType;
			return this;
		}

		/**
		 * Build the call.
		 *
		 * @return new call
		 */
		public HttpCall build()
		{
			StringBuilder uri = new StringBuilder();

			if (path.startsWith("http://") || path.startsWith("https://")) uri.append(path);
			else
			{
				String root = base.toString();
				uri.append(root.endsWith("/") ? root.substring(0, root.length() - 1) : root);
				if (!path.isEmpty() && !path.startsWith("/")) uri.append('/');
				uri.append(path);
			}

			if (!query.isEmpty()) uri.append(uri.indexOf("?") >= 0 ? '&' : '?').append(String.join("&", query));

			boolean safe = idempotent != null ? idempotent : IDEMPOTENT_METHODS.contains(method);

			return new HttpCall(method, URI.create(uri.toString()), headers, body, timeout, safe, retryEnabled,
					throwOnError, operation, itemType);
		}

		private static String encode(String text)
		{
			return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
		}
	}
}
