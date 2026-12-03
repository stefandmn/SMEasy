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

import org.smeasy.shell.Shell;
import org.smeasy.shell.ShellAction;
import org.smeasy.shell.ShellContext;
import org.smeasy.shell.ShellOptions;
import org.smeasy.shell.ShellResult;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * <code>help</code>: the list of actions, or the help of one action.
 */
public final class HelpAction implements ShellAction
{
	@Override
	public String name()
	{
		return "help";
	}

	@Override
	public String description()
	{
		return "List the actions, or show the help of one action";
	}

	@Override
	public String usage()
	{
		return "help [<action>]\n  Every action also accepts -help.";
	}

	@Override
	public ShellResult run(ShellOptions options, ShellContext context)
	{
		if (!options.arguments().isEmpty())
		{
			context.out().println(Shell.help(context.shell().action(options.arguments().get(0))));
			return ShellResult.NONE;
		}

		List<List<String>> rows = new ArrayList<>();
		for (ShellAction action : context.shell().actions()) rows.add(Arrays.asList(action.name(), action.description()));

        ActionUtility.table(context.out(), Arrays.asList("Action", "Description"), rows);

        context.out().println("\nSyntax: <action> [arguments] [-key value | -flag] ...: after the action, any order.");
		context.out().println("\nConnector: always -config <conn>, a name shown by \"list\" (command line: also a file, demo =\n"
				+ "  conf/demo.properties, or a path); left out, the default connector. Details: help info.");
		context.out().println("\nTemplates: ${S.attr}, ${T.attr}, ${A}, ${= jexl}. Help of one action: help <action> or <action> -help.");
		context.out().println("\nLogs of one command: -loglevel debug (all of SMEasy) or -loglevel snow=debug,core.http=trace (parts).");

        return ShellResult.NONE;
	}
}
