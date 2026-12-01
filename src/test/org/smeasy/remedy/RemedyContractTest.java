package org.smeasy.remedy;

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
 * Connector contract executed on a live AR System server over the AR Java API (needs the BMC jars, see
 * <code>remedy.api.dir</code> in <code>build.xml</code>). The form must accept entries with only the two text
 * fields set, and have an attachment field; it is configured in the private connector file, like
 * <code>HelixContractTest</code>:
 * <pre>
 * url            = arsys://&lt;server&gt;:&lt;port&gt;
 * contract.form  = SMEasy:Contract       (default)
 * contract.text  = Short Description     (default; at least 60 characters)
 * contract.other = Notes                 (default; a character field)
 * </pre>
 */
@EnabledIfSystemProperty(named = ConnectorContractTest.CONFIG_PROPERTY, matches = ".+")
class RemedyContractTest extends ConnectorContractTest
{
	@Override
	protected String connectorType()
	{
		return RemedyConnector.TYPE;
	}

	@Override
	protected String type()
	{
		return setting("contract.form", "SMEasy:Contract");
	}

	@Override
	protected String text()
	{
		return setting("contract.text", "Short Description");
	}

	@Override
	protected String other()
	{
		return setting("contract.other", "Notes");
	}

	@Override
	protected String missingId()
	{
		return "000000000999999";
	}
}
