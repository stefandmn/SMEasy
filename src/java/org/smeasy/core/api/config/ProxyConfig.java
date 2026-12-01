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
 * Proxy configuration.
 *
 * @param type     proxy type, e.g. <code>http</code>
 * @param host     proxy host
 * @param port     proxy port
 * @param username user name, <code>null</code> if no authentication
 * @param password password
 */
public record ProxyConfig(String type, String host, int port, String username, String password)
{
	/**
	 * Validates the components and applies defaults.
	 *
	 * @param type     proxy type, e.g. <code>http</code>
	 * @param host     proxy host
	 * @param port     proxy port
	 * @param username user name, <code>null</code> if no authentication
	 * @param password password
	 */
	public ProxyConfig
	{
		Objects.requireNonNull(host, "host");
		if (port < 1 || port > 65535) throw new IllegalArgumentException("Invalid proxy port: " + port);
		type = type != null ? type : "http";
	}

	/**
	 * Get a textual representation, with the password masked.
	 *
	 * @return description
	 */
	@Override
	public String toString()
	{
		return "ProxyConfig[type=" + type + ", host=" + host + ", port=" + port + ", username=" + username
				+ ", password=" + AuthConfig.mask(password) + "]";
	}
}
