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

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.Set;

/**
 * Immutable registry built from a list of providers.
 */
final class SimpleConnectorRegistry implements ConnectorRegistry
{
	private final Map<String, ConnectorProvider> providers = new LinkedHashMap<>();

	SimpleConnectorRegistry(List<ConnectorProvider> providers)
	{
		providers.forEach(provider -> this.providers.putIfAbsent(provider.type(), provider));
	}

	static SimpleConnectorRegistry fromServiceLoader()
	{
		List<ConnectorProvider> providers = new ArrayList<>();
		ServiceLoader.load(ConnectorProvider.class, ConnectorRegistry.class.getClassLoader()).forEach(providers::add);

		return new SimpleConnectorRegistry(providers);
	}

	@Override
	public Optional<ConnectorProvider> provider(String type)
	{
		return Optional.ofNullable(providers.get(type));
	}

	@Override
	public Set<String> types()
	{
		return Collections.unmodifiableSet(providers.keySet());
	}
}
