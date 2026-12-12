package org.smeasy.core.http.auth;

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

import org.smeasy.core.api.config.AuthConfig;
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.exception.ConnectorConfigException;
import org.smeasy.core.http.HttpTransport;
import org.smeasy.core.spi.AuthProvider;
import org.smeasy.core.spi.TokenStore;

import java.net.URI;
import java.time.Clock;

/**
 * Creates the {@link AuthProvider} matching the authentication configuration of a connector.
 */
public final class AuthProviders
{
	private AuthProviders()
	{
	}

	/**
	 * Create the authentication of a connector.
	 *
	 * @param config           connector configuration
	 * @param tokenTransport   transport without authentication, used for the token endpoint
	 * @param defaultTokenPath token endpoint of the platform when the configuration gives none
	 *                         (e.g. <code>/oauth_token.do</code>), relative to the base URL
	 * @param store            token store, <code>null</code> for an {@link InMemoryTokenStore}
	 * @return authentication provider, <code>null</code> for {@link AuthConfig.Type#NONE} (no Authorization header)
	 * @throws ConnectorConfigException if the configuration has no authentication
	 */
	public static AuthProvider create(ConnectorConfig config, HttpTransport tokenTransport, String defaultTokenPath, TokenStore store)
	{
		AuthConfig auth = config.auth();
		if (auth == null) throw new ConnectorConfigException("Connector '" + config.name() + "' has no authentication configured (auth.type)");

		TokenStore tokens = store != null ? store : new InMemoryTokenStore();

		switch (auth.type())
		{
			case NONE:
				return null;
			case BASIC:
				return new BasicAuthProvider(auth);
			case OAUTH_CLIENT_CREDENTIALS:
				return new BearerAuthProvider(new ClientCredentialsTokenProvider(endpoint(config, auth, tokenTransport, defaultTokenPath),
						auth, tokens, config.name() + ":" + auth.clientId(), null, null));
			default:
				return new BearerAuthProvider(new PasswordTokenProvider(endpoint(config, auth, tokenTransport, defaultTokenPath),
						auth, tokens, config.name() + ":" + auth.clientId() + ":" + auth.username(), null, null));
		}
	}

	/**
	 * Create the OAuth token endpoint of a connector.
	 *
	 * @param config           connector configuration
	 * @param auth             OAuth authentication configuration
	 * @param tokenTransport   transport without authentication
	 * @param defaultTokenPath default token path of the platform
	 * @return token endpoint
	 */
	private static OAuthTokenEndpoint endpoint(ConnectorConfig config, AuthConfig auth, HttpTransport tokenTransport, String defaultTokenPath)
	{
		return new OAuthTokenEndpoint(tokenTransport, tokenUrl(config, auth.tokenUrl(), defaultTokenPath), Clock.systemUTC());
	}

	/**
	 * Resolve the token endpoint URL: absolute as configured, or relative to the base URL.
	 *
	 * @param config      connector configuration
	 * @param configured  configured token URL, <code>null</code> if none
	 * @param defaultPath default token path of the platform
	 * @return absolute token URL
	 * @throws ConnectorConfigException if no token URL is known
	 */
	static URI tokenUrl(ConnectorConfig config, String configured, String defaultPath)
	{
		String value = configured != null ? configured : defaultPath;
		if (value == null) throw new ConnectorConfigException("Connector '" + config.name() + "' has no OAuth token URL (token.url)");

		URI uri = URI.create(value);
		if (uri.isAbsolute()) return uri;

		String base = config.url().toString();
		return URI.create((base.endsWith("/") ? base.substring(0, base.length() - 1) : base) + (value.startsWith("/") ? value : "/" + value));
	}
}
