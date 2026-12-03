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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

/**
 * <code>run</code>: executes job files, or lists those of the job folder (no argument). A job is given by name, the
 * file <code>&lt;name&gt;.properties</code> of the job folder ({@link ShellContext#jobs()}: <code>conf/jobs</code> on the
 * command line, <code>etc/jobs</code> in Karaf), or by path. A job file is a properties file (UTF-8) with the key <code>action</code> and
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
	private static final Logger log = LoggerFactory.getLogger(RunAction.class);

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
		return "run <job> [<job2> ...] [-option value ...]\n"
				+ "  <job>               a name: the job file <name>.properties of the job folder (command line: conf/jobs,\n"
				+ "                      Karaf: etc/jobs; system property smeasy.jobs to share one folder), else a file path\n"
				+ "  (no job)            list the jobs of the job folder\n"
				+ "  A job file holds 'action = <action>' and the options of the action without the leading dash:\n"
				+ "    config = pdi, item = incident, op = update, Q.active = true, D.urgency = 3, call = data, call.op = create, ...\n"
				+ "    description = <text> is shown by the list\n"
				+ "  Options given here override the job files (e.g. -config prod).\n"
				+ "Examples: run                      (list the jobs)\n"
				+ "          run check                (conf/jobs/check.properties, Karaf: etc/jobs/check.properties)\n"
				+ "          run /opt/jobs/migrate-incidents.properties -limit 10";
	}

	@Override
	public ShellResult run(ShellOptions options, ShellContext context)
	{
		if (options.arguments().isEmpty()) return list(context);

		ShellResult result = ShellResult.NONE;
		for (String name : options.arguments())
		{
			Path file = file(context.text(name), context);
			Properties properties = load(file);

			String action = properties.getProperty("action");
			if (action == null) throw new ShellException("Job file " + file + " has no 'action'");
			properties.remove("action");
			properties.remove("description");

			ShellOptions job = ShellOptions.fromProperties(properties);
			for (String key : options.keys()) job.set(key, options.get(key));

			context.out().println("Job " + file.getFileName() + ": " + action);
			log.info("Job {} ({}): {}", file.getFileName(), file, action);

            result = result.plus(context.shell().run(context, action, job));
		}
		return result;
	}

	/**
	 * Get the file of a job: a name without folder is looked up in the job folder (as given, then with
	 * <code>.properties</code>), else, as any other value, it is a path (absolute, or relative to the working directory).
	 *
	 * @param name    name or path
	 * @param context context giving the job folder and the working directory
	 * @return file
	 */
	static Path file(String name, ShellContext context)
	{
		if (!name.contains("/") && !name.contains("\\"))
		{
			Path folder = context.jobs();
			if (Files.isRegularFile(folder.resolve(name))) return folder.resolve(name);
			if (Files.isRegularFile(folder.resolve(name + ".properties"))) return folder.resolve(name + ".properties");
		}
		return context.file(name);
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
			throw new UncheckedIOException("Cannot read job file " + file + ": " + e.getMessage(), e);
		}
		return properties;
	}

	/**
	 * List the jobs of the job folder: name, action and description (the <code>description</code> key, else the first
	 * comment line of the file).
	 */
	private static ShellResult list(ShellContext context)
	{
		Path folder = context.jobs();
		List<List<String>> rows = new ArrayList<>();

		if (Files.isDirectory(folder))
		{
			List<Path> files = new ArrayList<>();
			try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder, "*.properties"))
			{
				for (Path entry : entries) files.add(entry);
			}
			catch (IOException e)
			{
				throw new UncheckedIOException("Cannot read " + folder + ": " + e.getMessage(), e);
			}
			Collections.sort(files);

			for (Path file : files)
			{
				Properties properties = load(file);
				String description = properties.getProperty("description");
				if (description == null) description = comment(file);

				String base = file.getFileName().toString();
				rows.add(Arrays.asList(base.substring(0, base.length() - ".properties".length()), text(properties.getProperty("action")), text(description)));
			}
		}

		ActionUtility.table(context.out(), Arrays.asList("Job", "Action", "Description"), rows);
		context.out().println(rows.size() + " job(s) in " + folder);
		return new ShellResult(rows.size(), 0, 0).with("count", rows.size());
	}

	private static String comment(Path file)
	{
		try
		{
			for (String line : Files.readAllLines(file, StandardCharsets.UTF_8))
			{
				String trimmed = line.trim();
				if (trimmed.isEmpty()) continue;
				if (!trimmed.startsWith("#")) return null;

				String text = trimmed.replaceFirst("^#+\\s*", "");
				if (!text.isEmpty()) return text;
			}
		}
		catch (IOException e)
		{
			// listed without a description
		}
		return null;
	}

	private static String text(String value)
	{
		return value != null ? value : "";
	}
}
