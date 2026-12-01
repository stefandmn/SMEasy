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

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Access token obtained from an authorization server.
 *
 * @param value        token value
 * @param type         token type, e.g. <code>Bearer</code>
 * @param expiresAt    expiry time, <code>null</code> if unknown
 * @param refreshToken refresh token, <code>null</code> if none
 */
public record AccessToken(String value, String type, Instant expiresAt, String refreshToken)
{
	/**
	 * Validates the components and applies defaults.
	 *
	 * @param value        token value
	 * @param type         token type, e.g. <code>Bearer</code>
	 * @param expiresAt    expiry time, <code>null</code> if unknown
	 * @param refreshToken refresh token, <code>null</code> if none
	 */
	public AccessToken
	{
		Objects.requireNonNull(value, "value");
		type = type != null ? type : "Bearer";
	}

	/**
	 * Check if the token expires within the given margin.
	 *
	 * @param now    current time
	 * @param margin renewal margin before expiry
	 * @return <code>true</code> if the token must be renewed
	 */
	public boolean expiresWithin(Instant now, Duration margin)
	{
		return expiresAt != null && !now.plus(margin).isBefore(expiresAt);
	}

	/**
	 * Get a textual representation, with the tokens masked.
	 *
	 * @return description
	 */
	@Override
	public String toString()
	{
		return "AccessToken[type=" + type + ", expiresAt=" + expiresAt + ", value=****" + (refreshToken != null ? ", refreshToken=****" : "") + "]";
	}
}
