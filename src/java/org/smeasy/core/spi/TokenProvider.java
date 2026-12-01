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

import org.smeasy.core.api.exception.AuthenticationException;

/**
 * Obtains and renews access tokens. Implementations must be thread-safe.
 */
public interface TokenProvider
{
	/**
	 * Get a valid token, renewing it before expiry.
	 *
	 * @return access token
	 * @throws AuthenticationException if no token can be obtained
	 */
	AccessToken token();

	/**
	 * Invalidate the current token, so the next call obtains a new one.
	 */
	void invalidate();
}
