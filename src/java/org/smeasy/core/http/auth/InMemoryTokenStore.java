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
import org.smeasy.core.spi.TokenStore;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Default {@link TokenStore}, keeping tokens in memory for the life of the process.
 */
public final class InMemoryTokenStore implements TokenStore
{
	private final Map<String, AccessToken> tokens = new ConcurrentHashMap<>();

	@Override
	public Optional<AccessToken> get(String key)
	{
		return Optional.ofNullable(tokens.get(key));
	}

	@Override
	public void put(String key, AccessToken token)
	{
		tokens.put(key, token);
	}

	@Override
	public void remove(String key)
	{
		tokens.remove(key);
	}
}
