package org.smeasy.core.api;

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
import org.smeasy.core.api.exception.ConnectorConfigException;
import org.smeasy.core.spi.ConnectorProvider;
import org.smeasy.core.spi.ConnectorRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Entry point of the library: creates connectors from their configuration.
 * <pre>
 * try (Connector connector = SMEasy.connect(ConfigMapper.fromProperties(Path.of("conf/pdi.properties"))))
 * {
 *     CoreItem incident = connector.read("incident", sysId);
 * }
 * </pre>
 */
public final class SMEasy
{
	private static final Logger log = LoggerFactory.getLogger(SMEasy.class);

	private SMEasy()
	{
        //nothing to do now
	}

	/**
	 * Information about the platform instance behind a connector ({@link Connector#info()}): product, version, build
	 * and database, plus every value read, under its native name.
	 *
	 * @param product         product, e.g. <code>ServiceNow</code>, <code>AR System</code>
	 * @param version         version or release, <code>null</code> if unknown
	 * @param build           build or patch, <code>null</code> if unknown
	 * @param database        database type, <code>null</code> if unknown
	 * @param databaseVersion database version, <code>null</code> if unknown
	 * @param details         all values read, by native name, in the order read
	 */
	public record ServerInfo(String product, String version, String build, String database, String databaseVersion, Map<String, String> details)
	{
		/**
		 * Validates the components and copies the details.
		 *
		 * @param product         product
		 * @param version         version or release, <code>null</code> if unknown
		 * @param build           build or patch, <code>null</code> if unknown
		 * @param database        database type, <code>null</code> if unknown
		 * @param databaseVersion database version, <code>null</code> if unknown
		 * @param details         all values read, by native name
		 */
		public ServerInfo
		{
			details = details != null ? Collections.unmodifiableMap(new LinkedHashMap<>(details)) : Collections.<String, String>emptyMap();
		}
	}

	/**
	 * Create a connector, finding the adapter of the configured type with {@link java.util.ServiceLoader}.
	 *
	 * @param config connector configuration
	 * @return new connector
	 * @throws ConnectorConfigException if no adapter is available for the configured type
	 */
	public static Connector connect(ConnectorConfig config)
	{
		return connect(config, ConnectorRegistry.defaultRegistry());
	}

	/**
	 * Create a connector, finding the adapter in an explicit registry (e.g. OSGi services).
	 *
	 * @param config   connector configuration
	 * @param registry registry of adapters
	 * @return new connector
	 * @throws ConnectorConfigException if no adapter is available for the configured type
	 */
	public static Connector connect(ConnectorConfig config, ConnectorRegistry registry)
	{
		Objects.requireNonNull(config, "config");
		Objects.requireNonNull(registry, "registry");

		ConnectorProvider provider = registry.provider(config.type())
				.orElseThrow(() -> new ConnectorConfigException("No connector provider available for type '"
						+ config.type() + "' (available: " + registry.types() + ")"));

		log.debug("Creating connector: {}", config);
		Connector connector = provider.create(config);
		log.info("Connector '{}' ({}) created for {}", config.name(), config.type(), config.url());

		return connector;
	}
}
