package org.smeasy.shell.actions;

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
import org.smeasy.shell.ShellAction;
import org.smeasy.shell.ShellContext;
import org.smeasy.shell.ShellOptions;
import org.smeasy.shell.ShellResult;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * <code>list</code>: the known connectors (Karaf: <code>Connector</code> services; command line: connector files) and
 * data sources (command line: source files, e.g. <code>type = jdbc</code>).
 */
public final class ListAction implements ShellAction
{
	@Override
	public String name()
	{
		return "list";
	}

	@Override
	public String description()
	{
		return "List the known connectors and data sources";
	}

	@Override
	public String usage()
	{
		return "list\n  Lists the connectors and the data sources (import -source) by name and type.";
	}

	@Override
	public ShellResult run(ShellOptions options, ShellContext context)
	{
		List<List<String>> rows = new ArrayList<>();
		for (String name : context.connectorNames())
		{
			Connector connector = context.connector(name);
			rows.add(Arrays.asList(name, connector.type(), connector.toString()));
		}
		for (String name : context.sourceNames())
		{
			try
			{
				Map<String, String> source = context.source(name);
				String where = source.get("url") != null ? source.get("url") : source.get("datasource") != null ? "DataSource " + source.get("datasource") : source.get("bootstrap.servers") + " " + source.get("topic");

                rows.add(Arrays.asList(name, source.get("type"), "source " + where));
			}
			catch (RuntimeException e)
			{
				// e.g. a secret reference that cannot be resolved: the other sources are still listed
				rows.add(Arrays.asList(name, "?", "source, error: " + e.getMessage()));
			}
		}

		ActionUtility.table(context.out(), Arrays.asList("Name", "Type", "Connector"), rows);

		return ShellResult.NONE;
	}
}
