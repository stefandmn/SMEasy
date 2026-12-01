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

import java.util.Arrays;
import java.util.Optional;
import java.util.Set;

/**
 * Registry of connector providers, by connector type.
 */
public interface ConnectorRegistry
{
	/**
	 * Find the provider of a connector type.
	 *
	 * @param type connector type
	 * @return the provider, if available
	 */
	Optional<ConnectorProvider> provider(String type);

	/**
	 * Get the available connector types.
	 *
	 * @return connector types
	 */
	Set<String> types();

	/**
	 * Get a registry of the providers found by {@link java.util.ServiceLoader}. When two providers declare the
	 * same type, the first one found wins.
	 *
	 * @return default registry
	 */
	static ConnectorRegistry defaultRegistry()
	{
		return SimpleConnectorRegistry.fromServiceLoader();
	}

	/**
	 * Get a registry of explicit providers.
	 *
	 * @param providers providers
	 * @return new registry
	 */
	static ConnectorRegistry of(ConnectorProvider... providers)
	{
		return new SimpleConnectorRegistry(Arrays.asList(providers));
	}
}
