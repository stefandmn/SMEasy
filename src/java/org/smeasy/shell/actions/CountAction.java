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

import org.smeasy.shell.ShellAction;
import org.smeasy.shell.ShellContext;
import org.smeasy.shell.ShellOptions;
import org.smeasy.shell.ShellResult;

/**
 * <code>count</code>: the number of matching items.
 */
public final class CountAction implements ShellAction
{
	@Override
	public String name()
	{
		return "count";
	}

	@Override
	public String description()
	{
		return "Count matching items";
	}

	@Override
	public String usage()
	{
		return "count <item> [-config <conn>] [-q <query> | -Q attr=value ... | -where <criteria>]\n" + ActionUtility.QUERY_HELP + "Examples: count incident -Q active=true   (default connector)\n"
				+ "          count incident -config pdi -Q active=true";
	}

	@Override
	public ShellResult run(ShellOptions options, ShellContext context)
	{
		String item = DescribeAction.required(options, context, 0, "item");
		long count = ActionUtility.connector(options, context).count(ActionUtility.query(item, options, context, 1));
		context.out().println(count);

        return new ShellResult(count, 0, 0).with("count", count);
	}
}
