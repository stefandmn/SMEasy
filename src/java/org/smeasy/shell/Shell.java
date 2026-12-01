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
	 * Run an action. <code>-help</code> prints the help of the action instead.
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
			context.out().println(action.usage());
			return ShellResult.NONE;
		}

		return action.run(options, context);
	}
}
