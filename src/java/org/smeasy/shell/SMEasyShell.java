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
 * key): every <code>*.properties</code> file of the <code>-config</code> directories (default
 * <code>~/.config/smeasy</code>) or the given files; the connector name is the <code>name</code> key, else the file
 * name. Connectors are created on first use and closed at the end. Exit code: 0 done, 1 error, 2 wrong usage.
 */
public final class SMEasyShell
{
	private final Map<String, Path> files = new LinkedHashMap<>();
	private final Map<String, Connector> connectors = new LinkedHashMap<>();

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

		while (tokens.size() > 1 && tokens.get(0).equals("-config"))
		{
			configs.add(Paths.get(tokens.get(1)));
			tokens = tokens.subList(2, tokens.size());
		}

		if (configs.isEmpty()) configs.add(Paths.get(System.getProperty("user.home"), ".config", "smeasy"));
		if (tokens.isEmpty()) tokens = Arrays.asList("help");

		try
		{
			for (Path config : configs) main.detect(config);

			Shell shell = new Shell();
			ShellContext context = new ShellContext(shell, main::connect, main.files::keySet, out, Paths.get("").toAbsolutePath());
			shell.run(context, tokens);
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

	private void register(Path file)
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

		if (properties.getProperty("type") == null) return;

		String base = file.getFileName().toString();

		files.put(properties.getProperty("name", base.substring(0, base.length() - ".properties".length())).trim(), file);
	}

	private Connector connect(String name)
	{
		Connector connector = connectors.get(name);

		if (connector == null && files.containsKey(name))
		{
			connector = SMEasy.connect(ConfigMapper.fromProperties(files.get(name)));
			connectors.put(name, connector);
		}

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
