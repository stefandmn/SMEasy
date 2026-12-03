package org.smeasy.helix.impl;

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
import org.smeasy.core.api.config.AuthConfig;
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.exception.AuthenticationException;
import org.smeasy.core.api.exception.ConnectorConfigException;
import org.smeasy.core.api.exception.ErrorDetails;
import org.smeasy.core.http.HttpBody;
import org.smeasy.core.http.HttpResult;
import org.smeasy.core.http.HttpTransport;
import org.smeasy.core.http.auth.AbstractOAuthTokenProvider;
import org.smeasy.core.spi.AccessToken;
import org.smeasy.core.spi.TokenStore;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * AR-JWT authentication of the AR REST API: <code>POST /api/jwt/login</code> with the user name and password as a
 * form; the response body is the token, sent as <code>Authorization: AR-JWT &lt;token&gt;</code>.
 * <code>POST /api/jwt/logout</code> releases the session (and the license it holds) when the connector is closed.
 * <p>
 * To verify on a server: the content type of the login response (plain text expected), the lifetime of the token
 * (no expiry is returned, see {@link HelixSettings#jwtTtl()}).
 */
public final class HelixJwtTokenProvider extends AbstractOAuthTokenProvider
{
	private static final Logger log = LoggerFactory.getLogger(HelixJwtTokenProvider.class);

	/** Token type of the authorization header. */
	public static final String TOKEN_TYPE = "AR-JWT";

	private final HttpTransport transport;
	private final AuthConfig auth;
	private final HelixSettings settings;
	private final TokenStore store;
	private final String key;

	/**
	 * Create the provider.
	 *
	 * @param transport transport without authentication
	 * @param config    connector configuration, with user name and password ({@link AuthConfig.Type#BASIC})
	 * @param settings  adapter settings
	 * @param store     token store
	 * @throws ConnectorConfigException if the configuration has no user name and password
	 */
	public HelixJwtTokenProvider(HttpTransport transport, ConnectorConfig config, HelixSettings settings, TokenStore store)
	{
		super(store, key(config), null, Clock.systemUTC());

		this.auth = config.auth();
		if (auth == null || auth.type() != AuthConfig.Type.BASIC)
		{
			throw new ConnectorConfigException("Connector '" + config.name() + "' needs user name and password (auth.type = basic) for the AR-JWT login");
		}

		this.transport = transport;
		this.settings = settings;
		this.store = store;
		this.key = key(config);
	}

	private static String key(ConnectorConfig config)
	{
		return config.name() + ":" + (config.auth() != null ? config.auth().username() : "");
	}

	@Override
	protected AccessToken obtain(AccessToken previous)
	{
		Map<String, String> form = new LinkedHashMap<>();
		form.put("username", auth.username());
		form.put("password", auth.password() != null ? auth.password() : "");
		form.put("authString", settings.authString());

		log.debug("[{}] AR-JWT login of user {}{}", transport.config().name(), auth.username(), previous != null ? " (token expired or rejected)" : "");
		HttpResult result = transport.execute(transport.call("POST", "/api/jwt/login")
				.header("Accept", "text/plain, */*")
				.body(HttpBody.ofForm(form))
				.idempotent(true)
				.throwOnError(false)
				.context("token", null)
				.build());

		String token = result.bodyAsString().trim();
		if (!result.isSuccess() || token.isEmpty())
		{
			throw new AuthenticationException("AR-JWT login failed", ErrorDetails.builder().connectorType(transport.config().type())
					.connectorName(transport.config().name()).operation("token").httpStatus(result.status())
					.nativeMessage(result.isSuccess() ? "Empty token" : HelixErrorMapper.message(result)).build());
		}

		return new AccessToken(token, TOKEN_TYPE, clock().instant().plus(settings.jwtTtl()), null);
	}

	/**
	 * Log out the current session, if any; failures are ignored.
	 */
	public void logout()
	{
		AccessToken token = store.get(key).orElse(null);
		if (token == null) return;
		log.debug("[{}] AR-JWT logout", transport.config().name());

		try
		{
			transport.execute(transport.call("POST", "/api/jwt/logout")
					.header("Authorization", TOKEN_TYPE + " " + token.value())
					.retryEnabled(false)
					.throwOnError(false)
					.context("logout", null)
					.build());
		}
		catch (RuntimeException e)
		{
			// best effort: the session expires on the server anyway
		}
		finally
		{
			store.remove(key);
		}
	}
}
