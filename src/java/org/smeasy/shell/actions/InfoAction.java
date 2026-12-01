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

import org.smeasy.core.api.SMEasy;
import org.smeasy.shell.ShellAction;
import org.smeasy.shell.ShellContext;
import org.smeasy.shell.ShellOptions;
import org.smeasy.shell.ShellResult;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * <code>info</code>: information about the platform instance of a connector (product, version, build, database and
 * the native details).
 */
public final class InfoAction implements ShellAction
{
	@Override
	public String name()
	{
		return "info";
	}

	@Override
	public String description()
	{
		return "Show the product, version, build and database of the instance";
	}

	@Override
	public String usage()
	{
		return "info [<conn>] [-details]\n"
				+ "  Prints product, version, build, database and database version; -details also prints every value read\n"
				+ "  (ServiceNow: system properties and, with basic authentication and the admin role, xmlstats.do;\n"
				+ "  AR System: server information).\n"
				+ "Examples: info -details                  (default connector)\n"
				+ "          info pdi -details              (connector pdi, same as: info -conn pdi -details)";
	}

	@Override
	public ShellResult run(ShellOptions options, ShellContext context)
	{
		SMEasy.ServerInfo info = context.connector(DescribeAction.required(options, context, 0, "conn")).info();
		PrintStream out = context.out();

		out.println("Product          : " + ActionUtility.text(info.product()));
		out.println("Version          : " + ActionUtility.text(info.version()));
		out.println("Build            : " + ActionUtility.text(info.build()));
		out.println("Database         : " + ActionUtility.text(info.database()));
		out.println("Database version : " + ActionUtility.text(info.databaseVersion()));

		if (options.flag("details") && !info.details().isEmpty())
		{
			List<List<String>> rows = new ArrayList<>();
			for (Map.Entry<String, String> detail : info.details().entrySet()) rows.add(Arrays.asList(detail.getKey(), ActionUtility.text(detail.getValue())));
			out.println();

			ActionUtility.table(out, Arrays.asList("Name", "Value"), rows);
		}

		return ShellResult.NONE.with("product", info.product()).with("version", info.version()).with("build", info.build())
				.with("database", info.database()).with("databaseVersion", info.databaseVersion()).with("details", info.details());
	}
}
