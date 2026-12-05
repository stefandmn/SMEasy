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
import java.io.PrintStream;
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
import java.util.Map;
import java.util.Properties;

/**
 * <code>run</code>: executes job files, or lists those of the job folder (no argument). A job is given by name, the
 * file <code>&lt;name&gt;.properties</code> of the job folder ({@link ShellContext#jobs()}: <code>conf/jobs</code> on the
 * command line, <code>etc/jobs</code> in Karaf), or by path. A job file is a properties file (UTF-8) with the key <code>action</code> and
 * the options of that action without the leading dash; nested actions use prefixed keys (<code>call.op</code>), data
 * values <code>D.attr</code>. Options given on the command line override the file. A file may hold several jobs: the
 * key <code>jobs</code> lists them, keys without a job prefix are shared, <code>&lt;job&gt;.&lt;key&gt;</code> belongs to
 * one job; <code>run file</code> runs them all in the order of <code>jobs</code>, <code>run file:a,b*</code> those
 * selected by names or patterns. The jobs of a file run one after the other, or at the same time with
 * <code>-parallel</code> (<code>parallel = true</code> in the file, <code>-parallel.max &lt;n&gt;</code>). Every line
 * of a job on the console starts with <code>[file:job]</code>, and its thread is named <code>file:job</code> (log).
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
				+ "  <file>:<jobs>       jobs of a file with several jobs: names or patterns, comma separated (incident:*-2021)\n"
				+ "  A file with several jobs: jobs = a, b, c; keys without prefix are shared, <job>.<key> belongs to one job:\n"
				+ "    jobs = hd-2021, wl-2021   action = data   config = test   hd-2021.item = HPD:Help Desk   hd-2021.where = ...\n"
				+ "    run incident runs all the jobs (in the order of 'jobs'), run incident:hd-2021 one of them\n"
				+ "  (no job)            list the jobs of the job folder\n"
				+ "  A job file holds 'action = <action>' and the options of the action without the leading dash:\n"
				+ "    config = pdi, item = incident, op = update, Q.active = true, D.urgency = 3, call = data, call.op = create, ...\n"
				+ "    description = <text> is shown by the list\n"
				+ "  Options given here override the job files (e.g. -config prod).\n"
				+ "  -parallel           the jobs of a file at the same time (also 'parallel = true' in the file; default: one after\n"
				+ "                      the other); -parallel.max <n> at most n at a time. Remedy/Helix AR: sessions = n in the connector\n"
				+ "  Every line of a job starts with [file:job]; in the log the thread is named file:job.\n"
				+ "Examples: run                      (list the jobs)\n"
				+ "          run check                (conf/jobs/check.properties, Karaf: etc/jobs/check.properties)\n"
				+ "          run /opt/jobs/migrate-incidents.properties -limit 10";
	}

	@Override
	public ShellResult run(ShellOptions options, ShellContext context)
	{
		if (options.arguments().isEmpty()) return list(context);

		ShellResult result = ShellResult.NONE;
		for (String argument : options.arguments())
		{
			String name = context.text(argument);
			String selector = null;
			int colon = name.lastIndexOf(':');
			if (colon > 1 && colon < name.length() - 1 && name.indexOf('/', colon) < 0 && name.indexOf('\\', colon) < 0)
			{
				selector = name.substring(colon + 1);
				name = name.substring(0, colon);
			}

			Path file = file(name, context);
			Properties properties = load(file);
			List<String> jobs = jobs(properties, file);
			if (jobs.isEmpty() && selector != null) throw new ShellException("Job file " + file + " has no 'jobs' list: " + argument);

			List<String> selected = jobs.isEmpty() ? Collections.singletonList((String) null) : select(jobs, selector, argument);
			String base = file.getFileName().toString().replaceFirst("\\.properties$", "");

			// the runs: label, action and options of every selected job
			List<Job> runs = new ArrayList<>();
			for (String job : selected)
			{
				Properties values = job == null ? properties : job(properties, jobs, job);
				String label = base + (job != null ? ":" + job : "");
				String action = values.getProperty("action");
				if (action == null) throw new ShellException("Job " + label + " has no 'action'");
				for (String key : new String[]{"action", "description", PARALLEL, PARALLEL + ".max"}) values.remove(key);

				ShellOptions jobOptions = ShellOptions.fromProperties(values);
				for (String key : options.keys())
				{
					if (!key.equals(PARALLEL) && !key.equals(PARALLEL + ".max")) jobOptions.set(key, options.get(key));
				}
				runs.add(new Job(label, action, jobOptions, file));
			}

			String parallel = options.has(PARALLEL) ? options.get(PARALLEL) : properties.getProperty(PARALLEL);
			if (runs.size() > 1 && parallel != null && !parallel.trim().equalsIgnoreCase("false"))
			{
				String max = options.has(PARALLEL + ".max") ? options.get(PARALLEL + ".max") : properties.getProperty(PARALLEL + ".max");
				result = result.plus(parallel(runs, max == null ? runs.size() : Integer.parseInt(max.trim()), context));
			}
			else
			{
				for (Job run : runs)
				{
					if (context.interrupted())
					{
						context.out().println("Interrupted");
						return result;
					}
					result = result.plus(run(run, context));
				}
			}
			if (context.interrupted()) return result;
		}
		return result;
	}

	/** Option running the jobs of a file at the same time (<code>-parallel</code>, <code>parallel = true</code>) */
	static final String PARALLEL = "parallel";

	/** A job to run: label (<code>file:job</code>), action, options, file */
	private record Job(String label, String action, ShellOptions options, Path file)
	{
	}

	/**
	 * Run a job: the lines of the job on the console start with <code>[label]</code>, the thread is named after the
	 * job (shown by the log), and the end of the job is reported with its counters and time.
	 */
	private static ShellResult run(Job job, ShellContext context)
	{
		Thread thread = Thread.currentThread();
		String name = thread.getName();
		PrefixOut out = new PrefixOut(context.out(), "[" + job.label() + "] ");
		PrintStream console = new PrintStream(out, true, StandardCharsets.UTF_8);
		long start = System.currentTimeMillis();
		try
		{
			thread.setName(job.label());
			console.println("Job " + job.label() + ": " + job.action());
			log.info("Job {} ({}): {}", job.label(), job.file(), job.action());

			ShellResult result = context.shell().run(context.withOut(console), job.action(), job.options());

			String end = "Job " + job.label() + " done: " + result.records() + " read, " + result.processed() + " processed, " + result.errors()
					+ " error(s), " + (System.currentTimeMillis() - start) / 1000 + "s";
			console.println(end);
			log.info(end);
			return result;
		}
		finally
		{
			console.flush();
			out.close();
			thread.setName(name);
		}
	}

	/**
	 * Run jobs at the same time, at most <code>max</code> of them; a failed job does not stop the others, the failures
	 * are reported at the end.
	 */
	private static ShellResult parallel(List<Job> runs, int max, ShellContext context)
	{
		int threads = Math.max(1, Math.min(max, runs.size()));
		context.out().println("Running " + runs.size() + " jobs in parallel (" + threads + " at a time)");
		log.info("Running {} jobs in parallel ({} at a time)", runs.size(), threads);

		java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(threads);
		Map<Job, java.util.concurrent.Future<ShellResult>> futures = new java.util.LinkedHashMap<>();
		for (Job run : runs) futures.put(run, pool.submit(() -> run(run, context)));
		pool.shutdown();

		ShellResult result = ShellResult.NONE;
		List<String> failed = new ArrayList<>();
		try
		{
			for (Map.Entry<Job, java.util.concurrent.Future<ShellResult>> future : futures.entrySet())
			{
				try
				{
					result = result.plus(future.getValue().get());
				}
				catch (java.util.concurrent.ExecutionException e)
				{
					Throwable cause = e.getCause() != null ? e.getCause() : e;
					failed.add(future.getKey().label());
					context.out().println("[" + future.getKey().label() + "] Job failed: " + cause.getMessage());
					log.error("Job {} failed: {}", future.getKey().label(), cause.getMessage(), cause);
				}
			}
		}
		catch (InterruptedException e)
		{
			pool.shutdownNow();
			Thread.currentThread().interrupt();
			context.out().println("Interrupted");
			return result;
		}

		if (!failed.isEmpty()) throw new ShellException(failed.size() + " job(s) failed: " + String.join(", ", failed));
		return result;
	}

	/**
	 * Console of a job: every line starts with a prefix, and is written in one piece, so that the lines of jobs
	 * running at the same time do not mix.
	 */
	private static final class PrefixOut extends java.io.OutputStream
	{
		private final PrintStream target;
		private final String prefix;
		private final java.io.ByteArrayOutputStream line = new java.io.ByteArrayOutputStream();

		PrefixOut(PrintStream target, String prefix)
		{
			this.target = target;
			this.prefix = prefix;
		}

		@Override
		public synchronized void write(int b)
		{
			line.write(b);
			if (b == '\n') emit();
		}

		@Override
		public synchronized void write(byte[] bytes, int offset, int length)
		{
			for (int i = offset; i < offset + length; i++) write(bytes[i]);
		}

		@Override
		public synchronized void close()
		{
			if (line.size() > 0) emit();
		}

		private void emit()
		{
			String text = new String(line.toByteArray(), StandardCharsets.UTF_8);
			line.reset();
			synchronized (target)
			{
				target.print(prefix + text);
				target.flush();
			}
		}
	}

	/**
	 * Get the jobs of a file with several jobs: the list of the key <code>jobs</code>, empty for a file of one job.
	 */
	private static List<String> jobs(Properties properties, Path file)
	{
		List<String> jobs = new ArrayList<>();
		String list = properties.getProperty("jobs");
		if (list == null) return jobs;

		for (String job : list.split(","))
		{
			String name = job.trim();
			if (name.isEmpty()) continue;
			if (name.contains(".") || name.contains(":") || name.contains("*") || name.contains("?") || PREFIXES.contains(name))
			{
				throw new ShellException("Job file " + file + ": job name '" + name + "' must have no . : * ? and must not be an option prefix " + PREFIXES);
			}
			if (!jobs.contains(name)) jobs.add(name);
		}
		return jobs;
	}

	/** Prefixes of options, not allowed as job names (a key <code>D.x</code> is a value, not a key of the job D) */
	private static final List<String> PREFIXES = Arrays.asList("D", "Q", "call", "lookup", "merge", "match", "source", "attachments", "progress",
			"state", "keys", "steps", "parallel");

	/**
	 * Select the jobs of a file: all of them in the order of <code>jobs</code>, or those matching the selector, names or
	 * patterns separated by commas (<code>*</code> any text, <code>?</code> one character), in the order of <code>jobs</code>.
	 */
	private static List<String> select(List<String> jobs, String selector, String argument)
	{
		if (selector == null) return jobs;

		List<java.util.regex.Pattern> patterns = new ArrayList<>();
		for (String part : selector.split(","))
		{
			String pattern = part.trim();
			if (pattern.isEmpty()) continue;
			patterns.add(java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(pattern).replace("*", "\\E.*\\Q").replace("?", "\\E.\\Q")));
		}

		List<String> selected = new ArrayList<>();
		for (String job : jobs)
		{
			for (java.util.regex.Pattern pattern : patterns)
			{
				if (pattern.matcher(job).matches())
				{
					selected.add(job);
					break;
				}
			}
		}
		if (selected.isEmpty()) throw new ShellException("No job matches " + argument + " (jobs: " + String.join(", ", jobs) + ")");
		return selected;
	}

	/**
	 * Get the options of one job of a file with several jobs: the keys without a job prefix (shared by all the jobs),
	 * then the keys <code>&lt;job&gt;.&lt;key&gt;</code> of this job, which override them.
	 */
	private static Properties job(Properties properties, List<String> jobs, String job)
	{
		Properties values = new Properties();
		for (String key : properties.stringPropertyNames())
		{
			if (key.equals("jobs")) continue;
			int dot = key.indexOf('.');
			if (dot > 0 && jobs.contains(key.substring(0, dot))) continue;
			values.setProperty(key, properties.getProperty(key));
		}

		String prefix = job + ".";
		for (String key : properties.stringPropertyNames())
		{
			if (key.startsWith(prefix)) values.setProperty(key.substring(prefix.length()), properties.getProperty(key));
		}
		return values;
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
				base = base.substring(0, base.length() - ".properties".length());
				List<String> jobs = jobs(properties, file);
				if (jobs.isEmpty())
				{
					rows.add(Arrays.asList(base, text(properties.getProperty("action")), text(description)));
					continue;
				}
				for (String job : jobs)
				{
					Properties values = job(properties, jobs, job);
					String text = values.getProperty("description", description);
					rows.add(Arrays.asList(base + ":" + job, text(values.getProperty("action")), text(text)));
				}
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
