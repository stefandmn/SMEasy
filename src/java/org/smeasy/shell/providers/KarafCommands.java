package org.smeasy.shell.providers;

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

import org.apache.karaf.shell.api.console.Command;
import org.apache.karaf.shell.api.console.CommandLine;
import org.apache.karaf.shell.api.console.Completer;
import org.apache.karaf.shell.api.console.Parser;
import org.apache.karaf.shell.api.console.Registry;
import org.apache.karaf.shell.api.console.Session;
import org.apache.karaf.shell.api.console.SessionFactory;
import org.osgi.framework.BundleContext;
import org.osgi.framework.InvalidSyntaxException;
import org.osgi.framework.ServiceReference;
import org.smeasy.core.api.Connector;
import org.smeasy.shell.Shell;
import org.smeasy.shell.ShellAction;
import org.smeasy.shell.ShellContext;
import org.smeasy.shell.ShellOptions;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;

/**
 * The shell actions as Karaf console commands <code>smeasy:&lt;action&gt;</code>, registered in the registry of the
 * Karaf session factory. Arguments are passed as they are to the action (same syntax as the command line); the
 * connectors are the OSGi <code>Connector</code> services by <code>name</code>.
 */
final class KarafCommands
{
	private static final String SCOPE = "smeasy";

	private final Registry registry;
	private final List<Command> commands = new ArrayList<>();

	private KarafCommands(Registry registry)
	{
		this.registry = registry;
	}

	/**
	 * Register the commands of all actions.
	 *
	 * @param bundle  context of the shell bundle (connector lookup)
	 * @param factory Karaf session factory
	 * @return the registered commands
	 */
	static KarafCommands register(BundleContext bundle, Object factory)
	{
		KarafCommands registered = new KarafCommands(((SessionFactory) factory).getRegistry());
		Shell shell = new Shell();
		for (ShellAction action : shell.actions())
		{
			Command command = new ActionCommand(bundle, shell, action);
			registered.registry.register(command);
			registered.commands.add(command);
		}
		return registered;
	}

	/**
	 * Remove the commands.
	 */
	void unregister()
	{
		for (Command command : commands) registry.unregister(command);
		commands.clear();
	}

	private static final class ActionCommand implements Command
	{
		private final BundleContext bundle;
		private final Shell shell;
		private final ShellAction action;

		ActionCommand(BundleContext bundle, Shell shell, ShellAction action)
		{
			this.bundle = bundle;
			this.shell = shell;
			this.action = action;
		}

		@Override
		public String getScope()
		{
			return SCOPE;
		}

		@Override
		public String getName()
		{
			return action.name();
		}

		@Override
		public String getDescription()
		{
			return action.description();
		}

		@Override
		public Completer getCompleter(boolean scoped)
		{
			return new Completer()
			{
				@Override
				public int complete(Session session, CommandLine commandLine, List<String> candidates)
				{
					return -1;
				}
			};
		}

		@Override
		public Parser getParser()
		{
			return null;
		}

		@Override
		public Object execute(Session session, List<Object> arguments)
		{
			List<String> tokens = new ArrayList<>();
			for (Object argument : arguments) tokens.add(String.valueOf(argument));

			ShellContext context = new ShellContext(shell, this::connector, this::names, session.getConsole(), session.currentDir());
			shell.run(context, action.name(), ShellOptions.parse(tokens));
			return null;
		}

		private Connector connector(String name)
		{
			try
			{
				Collection<ServiceReference<Connector>> references = bundle.getServiceReferences(Connector.class, "(name=" + escape(name) + ")");
				return references.isEmpty() ? null : bundle.getService(references.iterator().next());
			}
			catch (InvalidSyntaxException e)
			{
				return null;
			}
		}

		private Collection<String> names()
		{
			Collection<String> names = new TreeSet<>();
			try
			{
				for (ServiceReference<Connector> reference : bundle.getServiceReferences(Connector.class, null))
				{
					Object name = reference.getProperty("name");
					if (name != null) names.add(String.valueOf(name));
				}
			}
			catch (InvalidSyntaxException e)
			{
				// no filter, cannot happen
			}
			return names;
		}

		private static String escape(String value)
		{
			return value.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)").replace("*", "\\*");
		}
	}
}
