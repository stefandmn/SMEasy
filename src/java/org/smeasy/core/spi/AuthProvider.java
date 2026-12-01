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
 * Applies authentication to the requests of a connector, as an <code>Authorization</code> header value
 * (Basic, Bearer, AR-JWT). Implementations must be thread-safe.
 */
public interface AuthProvider
{
	/**
	 * Get the value of the <code>Authorization</code> header for the next request, obtaining or renewing
	 * credentials when needed.
	 *
	 * @return header value, e.g. <code>Bearer eyJ...</code>
	 * @throws AuthenticationException if credentials cannot be obtained
	 */
	String authorization();

	/**
	 * Invalidate the current credentials, after an unexpected 401, so the next call obtains new ones.
	 */
	default void invalidate()
	{
        //null impl here
	}
}
