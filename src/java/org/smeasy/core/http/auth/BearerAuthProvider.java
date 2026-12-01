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

import org.smeasy.core.spi.AccessToken;
import org.smeasy.core.spi.AuthProvider;
import org.smeasy.core.spi.TokenProvider;

import java.util.Objects;

/**
 * Token-based authentication (<code>Authorization: Bearer &lt;token&gt;</code>). On an unexpected 401 the
 * transport invalidates the token and repeats the call once.
 */
public final class BearerAuthProvider implements AuthProvider
{
	private final TokenProvider tokens;

	/**
	 * Create a provider.
	 *
	 * @param tokens token provider
	 */
	public BearerAuthProvider(TokenProvider tokens)
	{
		this.tokens = Objects.requireNonNull(tokens, "tokens");
	}

	@Override
	public String authorization()
	{
		AccessToken token = tokens.token();
		return token.type() + " " + token.value();
	}

	@Override
	public void invalidate()
	{
		tokens.invalidate();
	}

	/**
	 * Get the token provider.
	 *
	 * @return token provider
	 */
	public TokenProvider tokens()
	{
		return tokens;
	}
}
