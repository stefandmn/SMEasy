package org.smeasy.snow.internal;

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
import org.smeasy.core.spi.ConnectorProvider;
import org.smeasy.snow.ServiceNowConnector;

/**
 * Provider of ServiceNow connectors (system <code>servicenow</code>), registered for {@link java.util.ServiceLoader}.
 */
public final class ServiceNowConnectorProvider implements ConnectorProvider
{
	@Override
	public String type()
	{
		return ServiceNowConnector.TYPE;
	}

	@Override
	public Connector create(ConnectorConfig config)
	{
		return ServiceNowConnector.create(config);
	}
}
