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
import org.smeasy.shell.ShellException;
import org.smeasy.shell.ShellOptions;
import org.smeasy.shell.ShellResult;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * <code>run</code>: executes job files. A job file is a properties file (UTF-8) with the key <code>action</code> and
 * the options of that action without the leading dash; nested actions use prefixed keys (<code>call.op</code>), data
 * values <code>D.attr</code>. Options given on the command line override the file.
 * <pre>
 * # migrate.properties
 * action          = data
 * config            = prod
 * item            = incident
 * source          = test
 * Q.active        = true
 * match           = correlation_id
 * op              = merge
 * D.correlation_id = ${S.$id}
 * force           = true
 * </pre>
 */
public final class RunAction implements ShellAction
{
	@Override
	public String name()
	{
		return "run";
	}

	@Override
	public String description()
	{
		return "Run job files (properties: action = ..., options without dash)";
	}

	@Override
	public String usage()
	{
		return "run <job.properties> [<job2.properties> ...] [-option value ...]\n"
				+ "  A job file holds 'action = <action>' and the options of the action without the leading dash:\n"
				+ "    config = pdi, item = incident, op = update, Q.active = true, D.urgency = 3, call = data, call.op = create, ...\n"
				+ "  Options given here override the job files (e.g. -config prod).\n"
				+ "Example: run ~/jobs/migrate-incidents.properties -limit 10";
	}

	@Override
	public ShellResult run(ShellOptions options, ShellContext context)
	{
		if (options.arguments().isEmpty()) throw new ShellException("No job file given");

		ShellResult result = ShellResult.NONE;
		for (String name : options.arguments())
		{
			Path file = context.file(context.text(name));
			Properties properties = new Properties();
			try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8))
			{
				properties.load(in);
			}
			catch (IOException e)
			{
				throw new UncheckedIOException("Cannot read job file " + file + ": " + e.getMessage(), e);
			}

			String action = properties.getProperty("action");
			if (action == null) throw new ShellException("Job file " + file + " has no 'action'");
			properties.remove("action");

			ShellOptions job = ShellOptions.fromProperties(properties);
			for (String key : options.keys()) job.set(key, options.get(key));

			context.out().println("Job " + file.getFileName() + ": " + action);
			result = result.plus(context.shell().run(context, action, job));
		}
		return result;
	}
}
