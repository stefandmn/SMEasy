package org.smeasy.core.api.config;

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

import org.smeasy.core.api.query.ItemQuery;

import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Configuration of a connector. Created with {@link #builder()} or from properties with {@link ConfigMapper}.
 *
 * @param name        connector name, e.g. <code>pdi</code>
 * @param type        connector type, selecting the adapter: <code>snow</code>, <code>helix</code>, ...
 * @param url         base URL of the platform
 * @param auth        authentication; required by the adapters that call a remote platform
 * @param timeout     default timeout of one call
 * @param pageSize    default page size
 * @param maxPageSize maximum page size accepted from callers
 * @param retry       automatic retry policy
 * @param tls         TLS configuration, <code>null</code> for the JVM default
 * @param proxy       proxy configuration, <code>null</code> for a direct connection
 * @param extra       adapter specific settings
 */
public record ConnectorConfig(String name, String type, URI url, AuthConfig auth, Duration timeout,
							  int pageSize, int maxPageSize, RetryPolicy retry, TlsConfig tls,
							  ProxyConfig proxy, Map<String, String> extra)
{
	/** Default timeout of one call. */
	public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(30);

	/** Default maximum page size. */
	public static final int DEFAULT_MAX_PAGE_SIZE = 1000;

	/**
	 * Validates the components and applies defaults.
	 *
	 * @param name        connector name, e.g. <code>pdi</code>
	 * @param type        connector type, selecting the adapter: <code>snow</code>, <code>helix</code>, ...
	 * @param url         base URL of the platform
	 * @param auth        authentication; required by the adapters that call a remote platform
	 * @param timeout     default timeout of one call
	 * @param pageSize    default page size
	 * @param maxPageSize maximum page size accepted from callers
	 * @param retry       automatic retry policy
	 * @param tls         TLS configuration, <code>null</code> for the JVM default
	 * @param proxy       proxy configuration, <code>null</code> for a direct connection
	 * @param extra       adapter specific settings
	 */
	public ConnectorConfig
	{
		Objects.requireNonNull(name, "name");
		Objects.requireNonNull(type, "type");
		Objects.requireNonNull(url, "url");
		timeout = timeout != null ? timeout : DEFAULT_TIMEOUT;
		if (pageSize < 1) throw new IllegalArgumentException("pageSize must be positive: " + pageSize);
		if (maxPageSize < pageSize) throw new IllegalArgumentException("maxPageSize (" + maxPageSize + ") must not be lower than pageSize (" + pageSize + ")");
		retry = retry != null ? retry : RetryPolicy.defaults();
		extra = extra != null ? Map.copyOf(extra) : Map.of();
	}

	/**
	 * Create a builder.
	 *
	 * @return new builder
	 */
	public static Builder builder()
	{
		return new Builder();
	}

	/**
	 * Builder of {@link ConnectorConfig}.
	 */
	public static final class Builder
	{
		private String name;
		private String type;
		private URI url;
		private AuthConfig auth;
		private Duration timeout = DEFAULT_TIMEOUT;
		private int pageSize = ItemQuery.DEFAULT_LIMIT;
		private int maxPageSize = DEFAULT_MAX_PAGE_SIZE;
		private RetryPolicy retry = RetryPolicy.defaults();
		private TlsConfig tls;
		private ProxyConfig proxy;
		private final Map<String, String> extra = new LinkedHashMap<>();

		private Builder()
		{
		}

		/**
		 * Set the connector name.
		 *
		 * @param name connector name
		 * @return this builder
		 */
		public Builder name(String name)
		{
			this.name = name;
			return this;
		}

		/**
		 * Set the connector type.
		 *
		 * @param type connector type
		 * @return this builder
		 */
		public Builder type(String type)
		{
			this.type = type;
			return this;
		}

		/**
		 * Set the base URL.
		 *
		 * @param url base URL
		 * @return this builder
		 */
		public Builder url(URI url)
		{
			this.url = url;
			return this;
		}

		/**
		 * Set the base URL.
		 *
		 * @param url base URL
		 * @return this builder
		 */
		public Builder url(String url)
		{
			return url(URI.create(url));
		}

		/**
		 * Set the authentication.
		 *
		 * @param auth authentication configuration
		 * @return this builder
		 */
		public Builder auth(AuthConfig auth)
		{
			this.auth = auth;
			return this;
		}

		/**
		 * Set the default timeout of one call.
		 *
		 * @param timeout timeout
		 * @return this builder
		 */
		public Builder timeout(Duration timeout)
		{
			this.timeout = timeout;
			return this;
		}

		/**
		 * Set the default page size.
		 *
		 * @param pageSize page size
		 * @return this builder
		 */
		public Builder pageSize(int pageSize)
		{
			this.pageSize = pageSize;
			return this;
		}

		/**
		 * Set the maximum page size.
		 *
		 * @param maxPageSize maximum page size
		 * @return this builder
		 */
		public Builder maxPageSize(int maxPageSize)
		{
			this.maxPageSize = maxPageSize;
			return this;
		}

		/**
		 * Set the retry policy.
		 *
		 * @param retry retry policy
		 * @return this builder
		 */
		public Builder retry(RetryPolicy retry)
		{
			this.retry = retry;
			return this;
		}

		/**
		 * Set the TLS configuration.
		 *
		 * @param tls TLS configuration
		 * @return this builder
		 */
		public Builder tls(TlsConfig tls)
		{
			this.tls = tls;
			return this;
		}

		/**
		 * Set the proxy configuration.
		 *
		 * @param proxy proxy configuration
		 * @return this builder
		 */
		public Builder proxy(ProxyConfig proxy)
		{
			this.proxy = proxy;
			return this;
		}

		/**
		 * Add an adapter specific setting.
		 *
		 * @param key   setting key
		 * @param value setting value
		 * @return this builder
		 */
		public Builder extra(String key, String value)
		{
			this.extra.put(key, value);
			return this;
		}

		/**
		 * Add adapter specific settings.
		 *
		 * @param extra settings
		 * @return this builder
		 */
		public Builder extra(Map<String, String> extra)
		{
			this.extra.putAll(extra);
			return this;
		}

		/**
		 * Build the configuration.
		 *
		 * @return new configuration
		 */
		public ConnectorConfig build()
		{
			return new ConnectorConfig(name, type, url, auth, timeout, pageSize, maxPageSize, retry, tls, proxy, extra);
		}
	}
}
