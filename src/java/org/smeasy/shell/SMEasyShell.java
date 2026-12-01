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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * The SMEasy shell on the command line, without Karaf:
 * <pre>
 * smeasy [-config &lt;dir|file&gt; ...] &lt;action&gt; [arguments] [options]
 * java -cp "libs/*:libs/optional/*" org.smeasy.shell.SMEasyShell list
 * </pre>
 * Connectors come from connector properties files (the format of {@link ConfigMapper}, with a <code>type</code>
 * key); the connector name is the <code>name</code> key, else the file name. A connector argument that is not a
 * known name is taken as a connector file: <code>info demo</code> reads <code>conf/demo.properties</code>,
 * <code>info /etc/smeasy/pdi.properties</code> that file. <code>-config</code> may stand anywhere on the line:
 * <ul>
 * <li>without <code>-config</code>: <code>conf/default.properties</code> of the SMEasy home, else every file of
 * <code>~/.config/smeasy</code>;</li>
 * <li><code>-config &lt;name&gt;</code> (no path): <code>conf/&lt;name&gt;</code> or
 * <code>conf/&lt;name&gt;.properties</code> of the SMEasy home, else the file or folder of that name;</li>
 * <li><code>-config &lt;path&gt;</code>: that file, or every <code>*.properties</code> file of that folder.</li>
 * </ul>
 * The SMEasy home is the system property <code>smeasy.home</code> (set by the launchers), else the folder of the
 * running jar (its parent when the jar is in <code>bin</code> or <code>libs</code>). Connectors are created on first
 * use and closed at the end. Exit code: 0 done, 1 error, 2 wrong usage.
 */
public final class SMEasyShell
{
	/** Folder of the configuration files in the SMEasy home */
	public static final String CONF = "conf";

	/** Configuration file used when no <code>-config</code> is given */
	public static final String DEFAULT_CONFIG = "default.properties";

	/** Help of the command line, printed after the list of the actions */
	static final String HELP = "Command line: smeasy <action> [<conn>] ... [-config <name|file|folder> ...]\n"
			+ "  <conn> may be a connector file: info demo = conf/demo.properties; info /etc/smeasy/pdi.properties.\n"
			+ "  Without <conn>: the connector of conf/default.properties (else of ~/.config/smeasy/*.properties).\n"
			+ "  -config (anywhere on the line) loads more connector files: a name of conf/, a file or a folder;\n"
			+ "  their connectors are then known by the \"name\" key of each file, else the file name.";

	private final Map<String, Path> files = new LinkedHashMap<>();
	private final Map<String, Connector> connectors = new LinkedHashMap<>();
	private Path conf;

	/**
	 * Run the shell as a standalone app.
	 *
	 * @param args <code>[-config &lt;dir|file&gt; ...] &lt;action&gt; [arguments] [options]</code>
	 */
	public static void main(String[] args)
	{
		System.exit(run(Arrays.asList(args), System.out, System.err));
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
		List<Path> configs = new ArrayList<>();

		Path conf = conf();
		main.conf = conf;

		// -config may stand anywhere on the line: before or after the action
		for (int i = 0; i + 1 < tokens.size(); )
		{
			if (tokens.get(i).equals("-config"))
			{
				configs.add(config(conf, tokens.get(i + 1)));
				tokens.remove(i + 1);
				tokens.remove(i);
			}
			else i++;
		}

		if (configs.isEmpty())
		{
			if (conf != null && Files.isRegularFile(conf.resolve(DEFAULT_CONFIG))) configs.add(conf.resolve(DEFAULT_CONFIG));
			else configs.add(Paths.get(System.getProperty("user.home"), ".config", "smeasy"));
		}
		if (tokens.isEmpty()) tokens = Arrays.asList("help");

		try
		{
			for (Path config : configs) main.detect(config);

			Shell shell = new Shell();
			ShellContext context = new ShellContext(shell, main::connect, main.files::keySet, out, Paths.get("").toAbsolutePath());
			shell.run(context, tokens);
			if (tokens.size() == 1 && tokens.get(0).equals("help")) out.println(HELP);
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
	 * Configuration given with <code>-config</code>: a name without path is looked up in the configuration folder
	 * first (as given, then with <code>.properties</code>).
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

	private static boolean hasType(Path file)
	{
		return load(file).getProperty("type") != null;
	}

	private void register(Path file)
	{
		Properties properties = load(file);

		if (properties.getProperty("type") == null) return;

		String base = file.getFileName().toString();

		files.put(properties.getProperty("name", base.substring(0, base.length() - ".properties".length())).trim(), file);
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
			if (Files.isRegularFile(candidate) && hasType(candidate)) file = candidate;
		}
		if (file == null) return null;

		connector = SMEasy.connect(ConfigMapper.fromProperties(file));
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
