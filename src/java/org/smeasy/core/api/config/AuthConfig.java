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

import java.util.Objects;

/**
 * Authentication configuration of a connector: one type for all methods, selected by {@link Type}.
 * Only the components used by the method are set; the others are <code>null</code>.
 * The textual representation masks the secrets.
 *
 * @param type         authentication method
 * @param username     user name (basic, OAuth password grant)
 * @param password     password (basic, OAuth password grant)
 * @param tokenUrl     OAuth token endpoint, <code>null</code> for the default endpoint of the platform
 * @param clientId     OAuth client identifier
 * @param clientSecret OAuth client secret
 * @param scope        OAuth scope, <code>null</code> if none
 */
public record AuthConfig(Type type, String username, String password, String tokenUrl, String clientId,
						 String clientSecret, String scope)
{
	/** Replacement text for secrets in textual representations. */
	public static final String MASK = "****";

	/**
	 * Authentication method.
	 */
	public enum Type
	{
		/** No authentication: no <code>Authorization</code> header (public endpoints, e.g. a pairing call). */
		NONE,

		/** HTTP basic authentication. */
		BASIC,

		/** OAuth 2.0 client credentials grant. */
		OAUTH_CLIENT_CREDENTIALS,

		/** OAuth 2.0 resource owner password grant, with refresh token support. */
		OAUTH_PASSWORD
	}

	/**
	 * Validates the components required by the authentication method.
	 *
	 * @param type         authentication method
	 * @param username     user name
	 * @param password     password
	 * @param tokenUrl     OAuth token endpoint
	 * @param clientId     OAuth client identifier
	 * @param clientSecret OAuth client secret
	 * @param scope        OAuth scope
	 */
	public AuthConfig
	{
		Objects.requireNonNull(type, "type");
		if (type == Type.BASIC || type == Type.OAUTH_PASSWORD) Objects.requireNonNull(username, "username");
		if (type == Type.OAUTH_CLIENT_CREDENTIALS || type == Type.OAUTH_PASSWORD) Objects.requireNonNull(clientId, "clientId");
	}

	/**
	 * Create an authentication that sends no credentials: the calls carry no <code>Authorization</code> header.
	 *
	 * @return authentication configuration
	 */
	public static AuthConfig none()
	{
		return new AuthConfig(Type.NONE, null, null, null, null, null, null);
	}

	/**
	 * Create a basic authentication.
	 *
	 * @param username user name
	 * @param password password
	 * @return authentication configuration
	 */
	public static AuthConfig basic(String username, String password)
	{
		return new AuthConfig(Type.BASIC, username, password, null, null, null, null);
	}

	/**
	 * Create an OAuth 2.0 client credentials authentication.
	 *
	 * @param tokenUrl     token endpoint, <code>null</code> for the default endpoint of the platform
	 * @param clientId     client identifier
	 * @param clientSecret client secret
	 * @param scope        requested scope, <code>null</code> if none
	 * @return authentication configuration
	 */
	public static AuthConfig oauthClientCredentials(String tokenUrl, String clientId, String clientSecret, String scope)
	{
		return new AuthConfig(Type.OAUTH_CLIENT_CREDENTIALS, null, null, tokenUrl, clientId, clientSecret, scope);
	}

	/**
	 * Create an OAuth 2.0 resource owner password authentication.
	 *
	 * @param tokenUrl     token endpoint, <code>null</code> for the default endpoint of the platform
	 * @param clientId     client identifier
	 * @param clientSecret client secret
	 * @param username     user name
	 * @param password     password
	 * @param scope        requested scope, <code>null</code> if none
	 * @return authentication configuration
	 */
	public static AuthConfig oauthPassword(String tokenUrl, String clientId, String clientSecret, String username, String password, String scope)
	{
		return new AuthConfig(Type.OAUTH_PASSWORD, username, password, tokenUrl, clientId, clientSecret, scope);
	}

	/**
	 * Mask a secret for textual representations.
	 *
	 * @param secret secret value
	 * @return mask, or <code>null</code> when the secret is <code>null</code>
	 */
	public static String mask(String secret)
	{
		return secret != null ? MASK : null;
	}

	/**
	 * Get a textual representation, with the secrets masked.
	 *
	 * @return description
	 */
	@Override
	public String toString()
	{
		StringBuilder text = new StringBuilder("AuthConfig[type=").append(type);
		if (username != null) text.append(", username=").append(username);
		if (password != null) text.append(", password=").append(MASK);
		if (tokenUrl != null) text.append(", tokenUrl=").append(tokenUrl);
		if (clientId != null) text.append(", clientId=").append(clientId);
		if (clientSecret != null) text.append(", clientSecret=").append(MASK);
		if (scope != null) text.append(", scope=").append(scope);

		return text.append(']').toString();
	}
}
