package org.smeasy.shell;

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

import org.smeasy.shell.actions.AttachmentAction;
import org.smeasy.shell.actions.CountAction;
import org.smeasy.shell.actions.DataAction;
import org.smeasy.shell.actions.DescribeAction;
import org.smeasy.shell.actions.ExportAction;
import org.smeasy.shell.actions.FlowAction;
import org.smeasy.shell.actions.HelpAction;
import org.smeasy.shell.actions.ImportAction;
import org.smeasy.shell.actions.InfoAction;
import org.smeasy.shell.actions.ListAction;
import org.smeasy.shell.actions.ReadAction;
import org.smeasy.shell.actions.RunAction;
import org.smeasy.shell.actions.SearchAction;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The SMEasy shell: a registry of {@link ShellAction}s, run from the Karaf console (<code>smeasy:&lt;action&gt;</code>),
 * from the command line (<code>smeasy &lt;action&gt; ...</code>) or from a job file (<code>run</code>).
 * <pre>
 * Shell shell = new Shell();
 * ShellResult result = shell.run(context, "data", ShellOptions.parse("-conn", "pdi", "-item", "incident", ...));
 * </pre>
 * Built-in actions: <code>list, info, describe, read, search, count, data, import, export, attachment, run, flow, help</code>.
 */
public final class Shell
{
	/** Connector argument in the syntax of the actions */
	static final String CONN = "[<conn>]";

	/** Meaning of the connector argument, printed with the help of the actions that take one */
	public static final String CONN_HELP = "  <conn>              connector (or -conn <conn>): a name shown by \"list\"; on the command line also a\n"
			+ "                      connector file, demo = conf/demo.properties, or a path. Left out: the default\n"
			+ "                      connector (the one named \"default\", else the only one known)";

	private final Map<String, ShellAction> actions = new LinkedHashMap<>();

	/**
	 * Create a shell with the built-in actions.
	 */
	public Shell()
	{
        //all implemented actions
		register(new ListAction());
		register(new InfoAction());
		register(new DescribeAction());
		register(new ReadAction());
		register(new SearchAction());
		register(new CountAction());
		register(new DataAction());
		register(new ImportAction());
		register(new ExportAction());
		register(new AttachmentAction());
		register(new RunAction());
		register(new FlowAction());
		register(new HelpAction());
	}

	/**
	 * Register an action (replaces an action of the same name).
	 *
	 * @param action action
	 * @return this shell
	 */
	public Shell register(ShellAction action)
	{
		actions.put(action.name(), action);
		return this;
	}

	/**
	 * Get the registered actions.
	 *
	 * @return actions, in registration order
	 */
	public Collection<ShellAction> actions()
	{
		return Collections.unmodifiableCollection(actions.values());
	}

	/**
	 * Get an action.
	 *
	 * @param name action name
	 * @return action
	 * @throws ShellException if there is no such action
	 */
	public ShellAction action(String name)
	{
		ShellAction action = actions.get(name);
		if (action == null) throw new ShellException("Unknown action '" + name + "'; known: " + actions.keySet());
		return action;
	}

	/**
	 * Run an action given as command line tokens: the action name, then its arguments and options.
	 *
	 * @param context context
	 * @param tokens  tokens
	 * @return counters
	 * @throws ShellException on wrong usage
	 */
	public ShellResult run(ShellContext context, List<String> tokens)
	{
		if (tokens.isEmpty()) throw new ShellException("No action given; known: " + actions.keySet());
		return run(context, tokens.get(0), ShellOptions.parse(new ArrayList<>(tokens.subList(1, tokens.size()))));
	}

	/**
	 * Run an action. <code>-help</code> prints the help of the action instead. The connector of an action whose syntax
	 * starts with <code>[&lt;conn&gt;]</code> is the first argument, or <code>-conn</code>, or the default connector
	 * ({@link ShellContext#defaultConnector()}) when both are left out: <code>info</code> = <code>info default</code>.
	 *
	 * @param context context
	 * @param name    action name
	 * @param options options
	 * @return counters
	 * @throws ShellException on wrong usage
	 */
	public ShellResult run(ShellContext context, String name, ShellOptions options)
	{
		ShellAction action = action(name);
		if (options.flag("help"))
		{
			context.out().println(help(action));
			return ShellResult.NONE;
		}

		return action.run(withConnector(name, action, options, context), context);
	}

	/**
	 * Put the connector first among the positional arguments of an action whose syntax starts with
	 * <code>[&lt;conn&gt;]</code>, when it is not already there: the value of <code>-conn</code>, else the default
	 * connector. <code>read -conn pdi incident 42</code> = <code>read pdi incident 42</code>; <code>search
	 * incident</code> = <code>search default incident</code>. A mistyped connector name in first position still fails.
	 */
	private static ShellOptions withConnector(String name, ShellAction action, ShellOptions options, ShellContext context)
	{
		String[] syntax = action.usage().split("\n", 2)[0].trim().split("\\s+");
		if (syntax.length < 2 || !syntax[0].equals(name) || !syntax[1].equals(CONN)) return options;

		int required = 1;
		while (required + 1 < syntax.length && syntax[required + 1].startsWith("<")) required++;

		List<String> arguments = options.arguments();
		if (arguments.size() >= required) return options;
		if (!arguments.isEmpty() && isConnector(context, arguments.get(0))) return options;

		String connector = options.has("conn") ? options.get("conn") : context.defaultConnector();
		return connector != null ? options.insertArgument(0, connector) : options;
	}

	private static boolean isConnector(ShellContext context, String name)
	{
		try
		{
			return context.connector(name) != null;
		}
		catch (ShellException e)
		{
			return false;
		}
	}

	/**
	 * Get the help of an action: its usage, with the meaning of <code>&lt;conn&gt;</code> under the syntax line when it
	 * takes one.
	 *
	 * @param action action
	 * @return help text
	 */
	public static String help(ShellAction action)
	{
		String[] usage = action.usage().split("\n", 2);
		boolean conn = usage[0].contains(CONN) || usage[0].contains("-conn");

		if (!conn) return action.usage();
		return usage[0] + "\n" + CONN_HELP + (usage.length > 1 ? "\n" + usage[1] : "");
	}
}
