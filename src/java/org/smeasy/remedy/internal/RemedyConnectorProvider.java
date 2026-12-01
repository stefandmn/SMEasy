package org.smeasy.remedy.internal;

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
import org.smeasy.core.spi.ConnectorProvider;
import org.smeasy.remedy.RemedyConnector;

/**
 * Provider of the Remedy connector, registered for {@link java.util.ServiceLoader}.
 */
public final class RemedyConnectorProvider implements ConnectorProvider
{
	@Override
	public String type()
	{
		return RemedyConnector.TYPE;
	}

	/**
	 * Create a connector.
	 *
	 * @param config connector configuration
	 * @return connector
	 * @throws ConnectorConfigException if the AR Java API of BMC is not on the class path
	 */
	@Override
	public Connector create(ConnectorConfig config)
	{
		try
		{
			return RemedyConnector.create(config);
		}
		catch (NoClassDefFoundError e)
		{
			throw new ConnectorConfigException("Connector '" + config.name() + "' (remedy) needs the AR Java API of BMC on the class path"
					+ " (arapi*.jar and log4j 1.2; with smeasy-cli.jar as remedy/arapi.jar and remedy/log4j.jar next to it)");
		}
	}
}
