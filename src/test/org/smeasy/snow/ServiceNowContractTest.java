package org.smeasy.snow;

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

import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.smeasy.contract.ConnectorContractTest;

/**
 * Connector contract executed on a live ServiceNow instance (<code>incident</code> table).
 */
@EnabledIfSystemProperty(named = ConnectorContractTest.CONFIG_PROPERTY, matches = ".+")
class ServiceNowContractTest extends ConnectorContractTest
{
	@Override
	protected String connectorType()
	{
		return ServiceNowConnector.TYPE;
	}

	@Override
	protected String type()
	{
		return "incident";
	}

	@Override
	protected String text()
	{
		return "short_description";
	}

	@Override
	protected String other()
	{
		return "description";
	}

	@Override
	protected String missingId()
	{
		return "0000000000000000000000000000beef";
	}
}
