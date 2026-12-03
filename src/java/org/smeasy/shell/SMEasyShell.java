package org.smeasy.shell;

/*
 * Copyright (c) 2026-2027 SMEasy Runtime
 *
 * This library, SMEasy Runtime and API for ServiceNow and BMC Helix/Remedy,
 * is free software ("Licensed Software"); you can redistribute it and/or modify it under the
 * terms of the GNU Lesser General Public License as published by the Free Software Foundation;
 * either version 2.1 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * including but not limited to, the implied warranty of MERCHANTABILITY, NONINFRINGEMENT,
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public License for more details.
 */

import org.smeasy.core.api.Connector;
import org.smeasy.core.api.SMEasy;
import org.smeasy.core.api.config.ConfigMapper;
import org.smeasy.core.api.exception.SMEasyException;
import org.smeasy.core.spi.SecretResolver;
import org.smeasy.shell.sources.JdbcReader;
import org.smeasy.shell.sources.KafkaReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.PrintStream;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * The SMEasy shell on the command line, without Karaf:
 * <pre>
 * smeasy &lt;action&gt; [arguments] [-config &lt;conn&gt;] [options]     (or: smeasy -config &lt;conn&gt; &lt;action&gt; ...)
 * java -cp "libs/*:libs/optional/*" org.smeasy.shell.SMEasyShell list
 * </pre>
 * Connectors are the connector properties files (the format of {@link ConfigMapper}, with a <code>type</code> key)
 * of the configuration folder: <code>conf</code> of the SMEasy home, else <code>~/.config/smeasy</code>. A connector
 * is named after its file (<code>pdi.properties</code> = <code>pdi</code>; a <code>name</code> key is not used).
 * <code>-config</code> takes such a name, or the path of a connector file elsewhere; without it the default connector
 * is used: <code>default.properties</code>, else the only connector of the folder.
 * <p>
 * The SMEasy home is the system property <code>smeasy.home</code> (set by the launchers), else the folder of the
 * running jar (its parent when the jar is in <code>bin</code> or <code>libs</code>). Connectors are created on first
 * use and closed at the end. Exit code: 0 done, 1 error, 2 wrong usage.
 */
public final class SMEasyShell
{
	private static final Logger log = LoggerFactory.getLogger(SMEasyShell.class);

	/** Folder of the configuration files in the SMEasy home */
	public static final String CONF = "conf";

	/** Connector file used when a command gives no <code>-config</code> */
	public static final String DEFAULT_CONFIG = "default.properties";

	/** Types of the data source files (read by <code>import -source</code>), not connectors */
	static final Set<String> SOURCE_TYPES = new HashSet<>(Arrays.asList(JdbcReader.TYPE, KafkaReader.TYPE));

	/** Folder of the JDBC drivers in the SMEasy home */
	static final String DRIVERS = "libs/jdbc";

	/** Folder of the job files in the configuration folder (<code>run &lt;name&gt;</code>) */
	static final String JOBS = "jobs";

	/** Folder of the import states in the configuration folder */
	static final String STATES = "state";

	/** Time given to a command to stop after Ctrl-C / SIGTERM, in milliseconds */
	static final long STOP_WAIT = 30000;

	/** Help of the command line, printed after the list of the actions */
	static final String HELP = "Command line: smeasy <action> [arguments] [-config <conn>] [options]\n"
			+ "  Connectors: the files of conf/ (else ~/.config/smeasy), named after the file: conf/pdi.properties = pdi.\n"
			+ "  -config pdi uses conf/pdi.properties; -config /path/x.properties a file elsewhere.\n"
			+ "  Without -config: conf/default.properties, else the only connector of conf/.\n"
			+ "  Data sources (import -source <name>): files of conf/ with type = jdbc (drivers in libs/jdbc) or kafka.\n"
			+ "  Jobs (run <name>): files of conf/jobs; run alone lists them.";

	private final Map<String, Path> files = new LinkedHashMap<>();
	private final Map<String, Path> sources = new LinkedHashMap<>();
	private final Map<String, Connector> connectors = new LinkedHashMap<>();
	private Path conf;

	/**
	 * Run the shell as a standalone app.
	 *
	 * @param args <code>[-config &lt;dir|file&gt; ...] &lt;action&gt; [arguments] [options]</code>
	 */
	public static void main(String[] args)
	{
		// Ctrl-C / SIGTERM: interrupt the command and let it stop cleanly (e.g. import -watch keeps its position)
		Thread command = Thread.currentThread();
		Thread stop = new Thread(() -> {
			command.interrupt();
			try
			{
				command.join(STOP_WAIT);
			}
			catch (InterruptedException e)
			{
				Thread.currentThread().interrupt();
			}
		}, "smeasy-stop");
		Runtime.getRuntime().addShutdownHook(stop);

		int code = run(Arrays.asList(args), System.out, System.err);
		try
		{
			Runtime.getRuntime().removeShutdownHook(stop);
		}
		catch (IllegalStateException e)
		{
			// stopping (Ctrl-C / SIGTERM): the JVM ends after the stop hook
			return;
		}
		System.exit(code);
	}

	/**
	 * Run the shell and return the exit code (API method)
	 *
	 * @param args arguments
	 * @param out  output
	 * @param err  error output
	 * @return exit code
	 */
	public static int run(List<String> args, PrintStream out, PrintStream err)
	{
		SMEasyShell main = new SMEasyShell();
		List<String> tokens = new ArrayList<>(args);
		Path folder = folder();

        main.conf = folder;

		// "smeasy -config pdi info" = "smeasy info -config pdi": the connector may also come before the action
		if (tokens.size() > 2 && tokens.get(0).equals("-config"))
		{
			List<String> moved = new ArrayList<>(tokens.subList(2, tokens.size()));
			moved.addAll(tokens.subList(0, 2));
			tokens = moved;
		}

		if (tokens.isEmpty()) tokens = Arrays.asList("help");
		if (tokens.size() == 1 && (tokens.get(0).equals("-version") || tokens.get(0).equals("--version"))) tokens = Arrays.asList("version");

		try
		{
			log.debug("Configuration folder {}", folder);
			main.detect(folder);

			Shell shell = new Shell();
			ShellContext context = new ShellContext(shell, main::connect, main.files::keySet, main::source, main.sources::keySet, out, Paths.get("").toAbsolutePath());
			context.shared().put(ShellContext.JOBS, folder.resolve(JOBS));
			shell.run(context, tokens);

            if (tokens.size() == 1 && tokens.get(0).equals("help")) out.println("\n"+ HELP);

            if (tokens.get(0).equals("list") && main.files.isEmpty())
			{
				out.println("No connector in " + folder + ": add a file <name>.properties with a \"type\" key (or fill in "
						+ DEFAULT_CONFIG + "); templates in " + folder.resolve("templates"));
			}

			return 0;
		}
		catch (ShellException e)
		{
			err.println("Error: " + e.getMessage());
			return 2;
		}
		catch (SMEasyException | UncheckedIOException e)
		{
			err.println("Error: " + e.getMessage());
			return 1;
		}
		finally
		{
			main.close();
		}
	}

	/**
	 * Configuration folder: <code>conf</code> of the SMEasy home when it exists, else <code>~/.config/smeasy</code>.
	 *
	 * @return folder of the connector files
	 */
	static Path folder()
	{
		Path conf = conf();
		return conf != null && Files.isDirectory(conf) ? conf : Paths.get(System.getProperty("user.home"), ".config", "smeasy");
	}

	/**
	 * Folder <code>conf</code> of the SMEasy home: the system property <code>smeasy.home</code>, else the folder of the
	 * running jar (its parent for a jar in <code>bin</code> or <code>libs</code>).
	 *
	 * @return configuration folder, or <code>null</code> if the home is unknown
	 */
	static Path conf()
	{
		String home = System.getProperty("smeasy.home");

		if (home != null && !home.trim().isEmpty()) return Paths.get(home.trim()).toAbsolutePath().normalize().resolve(CONF);

		try
		{
			Path code = Paths.get(SMEasyShell.class.getProtectionDomain().getCodeSource().getLocation().toURI());
			if (!Files.isRegularFile(code)) return null;

			Path folder = code.toAbsolutePath().getParent();
			String name = folder.getFileName() != null ? folder.getFileName().toString() : "";

			if ((name.equals("bin") || name.equals("libs")) && folder.getParent() != null) folder = folder.getParent();

			return folder.resolve(CONF);
		}
		catch (Exception e)
		{
			return null;
		}
	}

	/**
	 * Connector file of a <code>-config</code> value: a name without path is looked up in the configuration folder (as
	 * given, then with <code>.properties</code>), else the value is a path.
	 *
	 * @param conf  configuration folder, or <code>null</code>
	 * @param value option value
	 * @return file or folder to read
	 */
	static Path config(Path conf, String value)
	{
		Path path = Paths.get(value);

		if (conf != null && !path.isAbsolute() && path.getNameCount() == 1)
		{
			if (Files.exists(conf.resolve(value))) return conf.resolve(value);
			if (Files.isRegularFile(conf.resolve(value + ".properties"))) return conf.resolve(value + ".properties");
		}

		return path;
	}

	private void detect(Path config)
	{
		if (Files.isRegularFile(config))
		{
			register(config);
			return;
		}

		if (!Files.isDirectory(config)) return;

		try (DirectoryStream<Path> entries = Files.newDirectoryStream(config, "*.properties"))
		{
			for (Path entry : entries) register(entry);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException("Cannot read " + config, e);
		}
	}

	private static Properties load(Path file)
	{
		Properties properties = new Properties();

		try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8))
		{
			properties.load(in);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException("Cannot read " + file, e);
		}

		return properties;
	}

	/**
	 * Name of the connector of a file: the file name without <code>.properties</code> (a <code>name</code> key of
	 * the file is not used on the command line).
	 */
	static String name(Path file)
	{
		String base = file.getFileName().toString();
		return base.endsWith(".properties") ? base.substring(0, base.length() - ".properties".length()) : base;
	}

	private static boolean hasType(Path file, boolean source)
	{
		String type = load(file).getProperty("type");
		return type != null && SOURCE_TYPES.contains(type.trim()) == source;
	}

	private void register(Path file)
	{
		String type = load(file).getProperty("type");

		if (type == null) return;

		if (SOURCE_TYPES.contains(type.trim())) sources.put(name(file), file);
		    else files.put(name(file), file);

		log.debug("{} '{}' ({}) from {}", SOURCE_TYPES.contains(type.trim()) ? "Source" : "Connector", name(file), type.trim(), file);
	}

	/**
	 * Definition of a data source: a known source, else a source file (<code>conf/&lt;name&gt;[.properties]</code> or a
	 * path). Secret references are resolved; <code>name</code> is the file name, <code>driver.path</code> defaults to
	 * <code>libs/jdbc</code> of the SMEasy home and <code>state.path</code> to <code>conf/state</code>.
	 */
	private Map<String, String> source(String name)
	{
		Path file = sources.get(name);
		if (file == null)
		{
			Path candidate = config(conf, name);
			if (Files.isRegularFile(candidate) && hasType(candidate, true)) file = candidate;
		}
		if (file == null) return null;

		Properties properties = load(file);
		SecretResolver resolver = SecretResolver.defaults();
		Map<String, String> definition = new LinkedHashMap<>();

		for (String key : properties.stringPropertyNames()) definition.put(key, resolver.resolve(properties.getProperty(key).trim()));
		definition.put("name", name(file));

		Path home = conf();
		if (home != null && home.getParent() != null) definition.putIfAbsent("driver.path", home.getParent().resolve(DRIVERS).toString());
		if (conf != null) definition.putIfAbsent("state.path", conf.resolve(STATES).toString());

		return definition;
	}

	private Connector connect(String name)
	{
		Connector connector = connectors.get(name);
		if (connector != null) return connector;

		// a known connector, else a connector file: conf/<name>[.properties] or a path
		Path file = files.get(name);
		if (file == null)
		{
			Path candidate = config(conf, name);
			if (Files.isRegularFile(candidate) && hasType(candidate, false)) file = candidate;
		}
		if (file == null) return null;

		Properties properties = load(file);
		properties.setProperty("name", name(file));

		connector = SMEasy.connect(ConfigMapper.fromProperties(properties, SecretResolver.defaults()));
		connectors.put(name, connector);

		return connector;
	}

	private void close()
	{
		for (Connector connector : connectors.values())
		{
			try
			{
				connector.close();
			}
			catch (RuntimeException e)
			{
				// nothing to do here
			}
		}
	}
}
