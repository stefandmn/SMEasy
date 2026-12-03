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
import org.smeasy.shell.ShellException;
import org.smeasy.shell.ShellOptions;
import org.smeasy.shell.sources.JdbcReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import javax.sql.DataSource;

/**
 * The shell actions as Karaf console commands <code>smeasy:&lt;action&gt;</code>, registered in the registry of the
 * Karaf session factory. Arguments are passed as they are to the action (same syntax as the command line); the
 * connectors are the OSGi <code>Connector</code> services by <code>name</code>.
 */
final class KarafCommands
{
	private static final Logger log = LoggerFactory.getLogger(KarafCommands.class);

	private static final String SCOPE = "smeasy";
	private static final String DATASOURCE_NAME = "dataSourceName";
	private static final String JNDI_NAME = "osgi.jndi.service.name";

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
		JdbcReader.dataSources(name -> dataSource(bundle, name));
		Shell shell = new Shell();
		for (ShellAction action : shell.actions())
		{
			Command command = new ActionCommand(bundle, shell, action);
			registered.registry.register(command);
			registered.commands.add(command);
		}
		log.info("{} commands smeasy:* registered in the Karaf console", registered.commands.size());
		return registered;
	}

	/**
	 * Remove the commands.
	 */
	void unregister()
	{
		for (Command command : commands) registry.unregister(command);
		log.info("Commands smeasy:* removed from the Karaf console");
		commands.clear();
		JdbcReader.dataSources(null);
	}

	/** Filter of the DataSource services with a name: pax-jdbc (dataSourceName) or JNDI (osgi.jndi.service.name) */
	private static final String NAMED = "(|(" + DATASOURCE_NAME + "=*)(" + JNDI_NAME + "=*))";

	/**
	 * Get a <code>DataSource</code> service by name.
	 */
	static DataSource dataSource(BundleContext bundle, String name)
	{
		try
		{
			String filter = "(|(" + DATASOURCE_NAME + "=" + escape(name) + ")(" + JNDI_NAME + "=" + escape(name) + "))";
			Collection<ServiceReference<DataSource>> references = bundle.getServiceReferences(DataSource.class, filter);
			return references.isEmpty() ? null : bundle.getService(references.iterator().next());
		}
		catch (InvalidSyntaxException e)
		{
			return null;
		}
	}

	/**
	 * Get the names of the <code>DataSource</code> services.
	 */
	static Collection<String> dataSourceNames(BundleContext bundle)
	{
		Collection<String> names = new TreeSet<>();
		try
		{
			for (ServiceReference<DataSource> reference : bundle.getServiceReferences(DataSource.class, NAMED))
			{
				Object name = reference.getProperty(DATASOURCE_NAME);
				if (name == null) name = reference.getProperty(JNDI_NAME);
				if (name != null) names.add(String.valueOf(name));
			}
		}
		catch (InvalidSyntaxException e)
		{
			// constant filter, cannot happen
		}
		return names;
	}

	/**
	 * Get the definition of a data source of Karaf: <code>type = jdbc</code> and the <code>datasource</code> to use;
	 * the states of <code>-state</code> go to <code>${karaf.data}/smeasy/state</code>.
	 */
	static Map<String, String> source(BundleContext bundle, String name)
	{
		if (!dataSourceNames(bundle).contains(name)) return null;

		Map<String, String> definition = new LinkedHashMap<>();
		definition.put("name", name);
		definition.put("type", JdbcReader.TYPE);
		definition.put("datasource", name);
		String data = System.getProperty("karaf.data");
		if (data != null) definition.put("state.path", Paths.get(data, "smeasy", "state").toString());
		return definition;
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
			String levels = takeLogLevel(tokens);

			ShellContext context = new ShellContext(shell, this::connector, this::names, name -> source(bundle, name), () -> dataSourceNames(bundle),
					session.getConsole(), directory(session));
			String etc = System.getProperty("karaf.etc");
			if (etc != null) context.shared().put(ShellContext.JOBS, Paths.get(etc, "jobs"));

			if (levels == null)
			{
				shell.run(context, action.name(), ShellOptions.parse(tokens));
				return null;
			}

			KarafLogging logging;
			try
			{
				logging = KarafLogging.apply(bundle, Shell.logLevels(levels), session.getConsole());
			}
			catch (NoClassDefFoundError e)
			{
				session.getConsole().println("Warning: -loglevel ignored, the Karaf log service is not available (feature log)");
				logging = null;
			}
			try
			{
				shell.run(context, action.name(), ShellOptions.parse(tokens));
			}
			finally
			{
				if (logging != null) logging.restore();
			}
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

	}

	/**
	 * Take <code>-loglevel &lt;value&gt;</code> out of the tokens of a command.
	 *
	 * @param tokens tokens, changed
	 * @return value, <code>null</code> when the option is not given
	 */
	static String takeLogLevel(List<String> tokens)
	{
		for (int i = 0; i < tokens.size(); i++)
		{
			if (!tokens.get(i).equals("-" + Shell.LOG_LEVEL)) continue;

			tokens.remove(i);
			if (i >= tokens.size()) throw new ShellException("-loglevel needs a level, e.g. -loglevel debug");
			return tokens.remove(i);
		}
		return null;
	}

	/**
	 * Get the directory of relative file names: the Karaf base folder, so that a relative path does not depend on the
	 * folder Karaf was started from (else the current directory of the session).
	 */
	private static java.nio.file.Path directory(Session session)
	{
		String base = System.getProperty("karaf.base");
		return base != null ? Paths.get(base) : session.currentDir();
	}

	private static String escape(String value)
	{
		return value.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)").replace("*", "\\*");
	}
}
