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
import org.smeasy.core.spi.AuthProvider;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * HTTP Basic authentication. The header value is computed once.
 */
public final class BasicAuthProvider implements AuthProvider
{
	private final String header;

	/**
	 * Create a provider.
	 *
	 * @param config Basic authentication configuration
	 */
	public BasicAuthProvider(AuthConfig config)
	{
		String credentials = config.username() + ":" + (config.password() != null ? config.password() : "");
		this.header = "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
	}

	@Override
	public String authorization()
	{
		return header;
	}

	/**
	 * Get a textual representation, without credentials.
	 *
	 * @return description
	 */
	@Override
	public String toString()
	{
		return "BasicAuthProvider";
	}
}
