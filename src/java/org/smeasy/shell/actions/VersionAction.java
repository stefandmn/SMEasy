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
import org.smeasy.core.spi.ConnectorRegistry;
import org.smeasy.shell.ShellAction;
import org.smeasy.shell.ShellContext;
import org.smeasy.shell.ShellOptions;
import org.smeasy.shell.ShellResult;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeSet;

/**
 * <code>version</code>: the version of SMEasy (read from <code>org/smeasy/core/api/version.properties</code> of
 * smeasy-core, written by the build) and of its environment: Java, operating system, SMEasy home, Karaf, connector
 * types available. On the command line also <code>smeasy -version</code>.
 */
public final class VersionAction implements ShellAction
{
	@Override
	public String name()
	{
		return "version";
	}

	@Override
	public String description()
	{
		return "Show the version of SMEasy and of its environment";
	}

	@Override
	public String usage()
	{
		return "version\n"
				+ "  The version of SMEasy (and its build time), Java, the operating system, the SMEasy home, Karaf and the\n"
				+ "  connector types available. On the command line also: smeasy -version";
	}

	@Override
	public ShellResult run(ShellOptions options, ShellContext context)
	{
		Properties version = version();
		String number = version.getProperty("version", "unknown");

		Map<String, String> lines = new LinkedHashMap<>();
		lines.put("Java", System.getProperty("java.version") + " (" + System.getProperty("java.vendor") + "), " + System.getProperty("java.home"));
		lines.put("System", System.getProperty("os.name") + " " + System.getProperty("os.version") + " (" + System.getProperty("os.arch") + ")");
		if (System.getProperty("smeasy.home") != null) lines.put("Home", System.getProperty("smeasy.home"));
		if (System.getProperty("karaf.version") != null) lines.put("Karaf", System.getProperty("karaf.version") + ", " + System.getProperty("karaf.base"));

		List<String> types = connectorTypes();
		if (!types.isEmpty()) lines.put("Connectors", String.join(", ", types));

		context.out().println(version.getProperty("name", "SMEasy") + " " + number + (version.getProperty("built") != null ? " (built " + version.getProperty("built") + ")" : ""));

        for (Map.Entry<String, String> line : lines.entrySet())
            context.out().println(String.format("%-11s: %s", line.getKey(), line.getValue()));

		return ShellResult.NONE.with("version", number).with("built", version.getProperty("built")).with("java", System.getProperty("java.version"));
	}

	/**
	 * Read the version file of smeasy-core.
	 *
	 * @return name, version and build time; empty when the file is missing (e.g. classes not built by Ant)
	 */
	static Properties version()
	{
		Properties version = new Properties();

		try (InputStream in = SMEasy.class.getResourceAsStream("version.properties"))
		{
			if (in != null) version.load(in);
		}
		catch (IOException e)
		{
			// unknown version
		}

		return version;
	}

	private static List<String> connectorTypes()
	{
		try
		{
			return new ArrayList<>(new TreeSet<>(ConnectorRegistry.defaultRegistry().types()));
		}
		catch (RuntimeException | LinkageError e)
		{
			return Arrays.asList();
		}
	}
}
