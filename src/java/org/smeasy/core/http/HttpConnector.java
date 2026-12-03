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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smeasy.core.api.Connector;
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.exception.ConnectorConfigException;
import org.smeasy.core.api.exception.ErrorDetails;
import org.smeasy.core.http.errors.HttpErrorMapper;
import org.smeasy.core.spi.AuthProvider;

import java.util.Objects;
import java.util.function.Function;

/**
 * Base class of the connectors working over HTTP (ServiceNow, BMC Helix): it owns the configuration and the
 * authenticated {@link HttpTransport} (client, TLS, proxy, retry) and adds {@link #invoke(InvokeRequest)} for
 * custom APIs of the platform.
 * <p>
 * An adapter provides its connector type, its error mapper, its authentication and the item operations.
 * Applications needing custom API calls test <code>connector instanceof HttpConnector</code>.
 */
public abstract class HttpConnector implements Connector
{
	private static final Logger log = LoggerFactory.getLogger(HttpConnector.class);

	private final String type;
	private final ConnectorConfig config;
	private final HttpTransport transport;
	private volatile boolean closed;

	/**
	 * Create the connector: checks the configured type and builds the authenticated transport.
	 *
	 * @param type   connector type of the adapter, e.g. <code>snow</code>
	 * @param config connector configuration
	 * @param mapper maps HTTP errors of the platform to exceptions
	 * @param auth   creates the authentication from an unauthenticated transport (used e.g. to get tokens)
	 * @throws ConnectorConfigException if the configuration is for another connector type
	 */
	protected HttpConnector(String type, ConnectorConfig config, HttpErrorMapper mapper, Function<HttpTransport, AuthProvider> auth)
	{
		this.type = Objects.requireNonNull(type, "type");
		this.config = Objects.requireNonNull(config, "config");

		if (!type.equals(config.type()))
		{
			throw new ConnectorConfigException("Connector '" + config.name() + "' has type '" + config.type() + "', expected '" + type + "'");
		}

		HttpTransport anonymous = new HttpTransport(HttpClients.create(config), config, null, mapper);
		this.transport = anonymous.withAuth(auth.apply(anonymous));
	}

	@Override
	public final String type()
	{
		return type;
	}

	@Override
	public final String name()
	{
		return config.name();
	}

	/**
	 * Call a custom API of the platform (e.g. a Scripted REST API), over the connector transport and
	 * authentication. Retried like any other call, except for POST.
	 *
	 * @param request API request
	 * @return API response, whatever its HTTP status
	 */
	public InvokeResponse invoke(InvokeRequest request)
	{
		checkOpen();

		HttpCall.Builder call = transport.call(request.method(), request.path())
				.query(request.query())
				.headers(request.headers())
				.throwOnError(false)
				.context("invoke", null);

		byte[] body = request.body();
		if (body != null) call.body(HttpBody.ofBytes(body, request.contentType()));

		HttpResult result = transport.execute(call.build());
		return new InvokeResponse(result.status(), result.headers(), result.body(), result.contentType());
	}

	/**
	 * Release the resources of the connector; later operations fail.
	 */
	@Override
	public void close()
	{
		if (!closed) log.info("Connector '{}' ({}) closed", name(), type());
		closed = true;
	}

	/**
	 * Get the configuration.
	 *
	 * @return connector configuration
	 */
	protected final ConnectorConfig config()
	{
		return config;
	}

	/**
	 * Get the authenticated transport.
	 *
	 * @return transport
	 */
	protected final HttpTransport transport()
	{
		return transport;
	}

	/**
	 * Fail if the connector is closed.
	 *
	 * @throws IllegalStateException if the connector is closed
	 */
	protected final void checkOpen()
	{
		if (closed) throw new IllegalStateException("Connector '" + config.name() + "' is closed");
	}

	/**
	 * Start the error details of an operation, with the connector type and name filled in.
	 *
	 * @param operation operation, e.g. <code>read</code>
	 * @param itemType  item type name, <code>null</code> if not applicable
	 * @return error details builder
	 */
	protected final ErrorDetails.Builder details(String operation, String itemType)
	{
		return ErrorDetails.builder().connectorType(type).connectorName(config.name()).operation(operation).itemType(itemType);
	}

	/**
	 * Get a textual representation of the connector.
	 *
	 * @return type, name and URL
	 */
	@Override
	public String toString()
	{
		return getClass().getSimpleName() + "[" + type + ":" + config.name() + ", " + config.url() + "]";
	}
}
