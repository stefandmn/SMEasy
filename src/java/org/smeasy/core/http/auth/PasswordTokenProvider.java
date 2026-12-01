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
import org.smeasy.core.api.exception.AuthenticationException;
import org.smeasy.core.spi.AccessToken;
import org.smeasy.core.spi.TokenStore;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * OAuth 2.0 resource owner password grant. On expiry the refresh token is tried first; if it is rejected,
 * the username and password are used again.
 */
public final class PasswordTokenProvider extends AbstractOAuthTokenProvider
{
	private final OAuthTokenEndpoint endpoint;
	private final AuthConfig config;

	/**
	 * Create a provider.
	 *
	 * @param endpoint token endpoint
	 * @param config   grant configuration
	 * @param store    token store
	 * @param key      key of the token in the store
	 * @param margin   renewal margin before expiry, <code>null</code> for the default
	 * @param clock    clock, <code>null</code> for the system clock
	 */
	public PasswordTokenProvider(OAuthTokenEndpoint endpoint, AuthConfig config, TokenStore store,
								 String key, Duration margin, Clock clock)
	{
		super(store, key, margin, clock);
		this.endpoint = endpoint;
		this.config = config;
	}

	@Override
	protected AccessToken obtain(AccessToken previous)
	{
		if (previous != null && previous.refreshToken() != null)
		{
			try
			{
				AccessToken token = endpoint.request(form("refresh_token", Map.of("refresh_token", previous.refreshToken())));

				// keep the refresh token when the server does not issue a new one
				return token.refreshToken() != null ? token
						: new AccessToken(token.value(), token.type(), token.expiresAt(), previous.refreshToken());
			}
			catch (AuthenticationException e)
			{
				// refresh token expired or revoked: fall back to the password grant
			}
		}

		Map<String, String> credentials = new LinkedHashMap<>();
		credentials.put("username", config.username());
		credentials.put("password", config.password());

		return endpoint.request(form("password", credentials));
	}

	private Map<String, String> form(String grant, Map<String, String> fields)
	{
		Map<String, String> form = new LinkedHashMap<>();
		form.put("grant_type", grant);
		form.put("client_id", config.clientId());
		form.put("client_secret", config.clientSecret());
		form.putAll(fields);
		form.put("scope", config.scope());

		return form;
	}
}
