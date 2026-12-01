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

import org.smeasy.core.api.Connector;
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.exception.ConnectorConfigException;

/**
 * Factory of connectors of one type, implemented by each adapter and registered in
 * <code>META-INF/services/org.smeasy.spi.ConnectorProvider</code> (and as OSGi service by <code>smeasy-osgi</code>).
 */
public interface ConnectorProvider
{
	/**
	 * Get the connector type handled by this provider.
	 *
	 * @return connector type, e.g. <code>snow</code>
	 */
	String type();

	/**
	 * Create a connector.
	 *
	 * @param config connector configuration
	 * @return new connector
	 * @throws ConnectorConfigException if the configuration is invalid for this connector type
	 */
	Connector create(ConnectorConfig config);
}
