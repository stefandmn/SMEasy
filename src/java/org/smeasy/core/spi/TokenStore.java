package org.smeasy.core.spi;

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

import java.util.Optional;

/**
 * Storage of access tokens, possibly shared between processes (e.g. a distributed cache).
 * Implementations must be thread-safe.
 */
public interface TokenStore
{
	/**
	 * Get a stored token.
	 *
	 * @param key token key (e.g. connector name and client identifier)
	 * @return the token, if stored
	 */
	Optional<AccessToken> get(String key);

	/**
	 * Store a token.
	 *
	 * @param key   token key
	 * @param token token
	 */
	void put(String key, AccessToken token);

	/**
	 * Remove a stored token.
	 *
	 * @param key token key
	 */
	void remove(String key);
}
