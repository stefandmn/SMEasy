package org.smeasy.helix.internal;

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

import org.smeasy.core.api.config.ConnectorConfig;

import java.time.Duration;
import java.util.Map;

/**
 * Settings of the Helix adapter, read from {@link ConnectorConfig#extra()}:
 * <ul>
 * 	<li><code>jwt.ttl.minutes</code>: lifetime assumed for an AR-JWT token before a new login (default 55; the
 * 	server default is one hour, a rejected token is renewed anyway);</li>
 * 	<li><code>auth.string</code>: authentication string sent with the login (authentication domain), optional.</li>
 * </ul>
 * Keys of the items: see {@link org.smeasy.core.api.config.KeyConfig}.
 *
 * @param jwtTtl      assumed lifetime of an AR-JWT token
 * @param authString  authentication string, <code>null</code> if none
 */
public record HelixSettings(Duration jwtTtl, String authString)
{
	/**
	 * Read the settings of a connector.
	 *
	 * @param config connector configuration
	 * @return settings
	 */
	public static HelixSettings from(ConnectorConfig config)
	{
		Map<String, String> extra = config.extra();
		return new HelixSettings(Duration.ofMinutes(Long.parseLong(extra.getOrDefault("jwt.ttl.minutes", "55"))),
				extra.get("auth.string"));
	}
}
