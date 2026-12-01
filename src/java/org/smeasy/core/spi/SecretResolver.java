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

import org.smeasy.core.api.exception.ConnectorConfigException;

/**
 * Resolves secret references in configuration values. The default implementation ({@link #defaults()})
 * replaces <code>${env:NAME}</code> with an environment variable and <code>${sys:NAME}</code> with a system
 * property; integrations may provide their own (e.g. a Karaf secret store).
 */
@FunctionalInterface
public interface SecretResolver
{
	/**
	 * Resolve all secret references contained in a value.
	 *
	 * @param value configuration value, possibly containing references
	 * @return resolved value; a value without references is returned unchanged
	 * @throws ConnectorConfigException if a reference cannot be resolved
	 */
	String resolve(String value);

	/**
	 * Get the default resolver, handling <code>${env:NAME}</code> and <code>${sys:NAME}</code>.
	 *
	 * @return default resolver
	 */
	static SecretResolver defaults()
	{
		return DefaultSecretResolver.INSTANCE;
	}
}
