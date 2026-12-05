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

import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.shell.ShellAction;
import org.smeasy.shell.ShellContext;
import org.smeasy.shell.ShellException;
import org.smeasy.shell.ShellOptions;
import org.smeasy.shell.ShellProgress;
import org.smeasy.shell.ShellResult;
import org.smeasy.shell.sources.JdbcReader;
import org.smeasy.shell.sources.KafkaReader;
import org.smeasy.shell.sources.SourceOptions;
import org.smeasy.shell.sources.SourceReader;
import org.smeasy.shell.sources.Sources;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * <code>import</code>: reads a data file, or a data source (<code>-source</code>, e.g. a database), row by row and runs
 * a nested action per row. The row is the variable <code>F</code>: columns by letter (<code>${A}</code>), by number
 * (<code>${1}</code>) and, with <code>-header</code>, by name (<code>${F.Name}</code>).
 * <p>
 * The nested action gets the options of the import that the import does not use itself, overridden by the
 * <code>call.*</code> options, so the common case needs no prefix:
 * <code>import -file a.csv -call data -config pdi -item incident -op create -D short_description=${A}</code>.
 * <p>
 * A data source (<code>-source</code>, without <code>-file</code>) is read by a query (<code>-sql</code>, or
 * <code>-table</code> and <code>-where</code>), with named parameters bound from the state or the variables. With
 * <code>-state</code> the position of the last processed row is saved after each batch (<code>-batch</code>, default
 * 500) and at the end, so that the next run goes on from there (at-least-once: after a failure the rows of the last
 * batch are read again; <code>-op merge</code> on a key makes that harmless). With <code>-file</code>,
 * <code>-source</code> stays an option of the nested action (the source connector of <code>data</code>).
 */
public final class ImportAction implements ShellAction
{
	private static final Logger log = LoggerFactory.getLogger(ImportAction.class);

	private static final Set<String> OWN = new HashSet<>(Arrays.asList("file", "type", "header", "separator", "charset", "sheet", "path", "skip",
			"limit", "when", "sleep", "call", "batch", "watch", "progress"));

	/** Options of a data source read, used by the import itself */
	private static final Set<String> OWN_SOURCE = new HashSet<>(Arrays.asList("source", "sql", "table", "where", "state", "state.column", "state.start",
			"window", "topic"));

	/** Rows processed between two commits of the position, by default */
	static final int BATCH = 500;

	@Override
	public String name()
	{
		return "import";
	}

	@Override
	public String description()
	{
		return "Run a nested action for every row of a file, URL, connector API, database or Kafka topic (csv, tsv, xml, json, xls, xlsx, jdbc, kafka)";
	}

	@Override
	public String usage()
	{
		return "import -file <file> -call <action> [options of the nested action]\n"
				+ "import -source <source> -sql <query> | -table <table> [-where <condition>] -call <action> [options]\n"
				+ "  -file <source>      file, URL http(s)://..., or connector API <conn>:/path?query (e.g. pdi:/api/now/table/incident)\n"
				+ "  -source <source>    data source of conf/ (type jdbc or kafka), or the path of a source file\n"
				+ "  -topic <t,u>        kafka: topics to read (default: the topic key of the source)\n"
				+ "  Database (jdbc): rows of a query:\n"
				+ "  -sql <query>        query with named parameters :name (state column, else a variable); or:\n"
				+ "  -table <t>          SELECT * FROM t, with -where <condition>\n"
				+ "  -state <job>        keep the position between runs: conf/state/<job>.properties (or a file path)\n"
				+ "  -state.column <c>   column giving the position, bound as :c (e.g. WHERE SEQ > :seq ORDER BY SEQ)\n"
				+ "  -state.start <v>    position of the first run (e.g. 0, 1970-01-01 00:00:00)\n"
				+ "  -window <n>         run the query again from the last position every n rows (no cursor open for hours)\n"
				+ "  -batch <n>          rows between two saves of the position (default 500)\n"
				+ "  -watch <s>          read again every s seconds until stopped (Ctrl-C / SIGTERM), e.g. a change table\n"
				+ "  -type <type>        csv|tsv|txt|xml|json|xls|xlsx (default: extension, else content type)\n"
				+ "  -path <a.b>         JSON: dotted path of the record array (default: the document or its first array)\n"
				+ "  -header             the first row holds the column names (${F.Name})\n"
				+ "  -separator <c>      separator of text files (default ',' / tab for tsv); -charset <name> (default UTF-8)\n"
				+ "  -sheet <name|n>     sheet of an Excel file (default: the first)\n"
				+ "  -skip <n>           skip the first n data rows; -limit <n> rows to process (empty rows are ignored)\n"
				+ "  -when <jexl>        condition on the row (F), e.g. F.B != ''\n"
				+ "  -call <action>      nested action, usually data; its options: unprefixed or call.<option>\n"
				+ "  -force              continue after an error; -sleep <ms> pause between rows\n"
				+ "  -progress           print a progress line every -chunk records (read, processed, outcomes, errors, time, rate);\n                      -progress.every <n> for another interval\n"
				+ "Variables: ${A}, ${B}, ... (columns), ${1}, ${2}, ... (column numbers), ${F.Name} (with -header)\n"
				+ "Variables: ${F.COLUMN} for a data source (column labels as given by the database)\n"
				+ "Examples:\n"
				+ "  import -file users.csv -header -call data -config pdi -item sys_user -op merge -match user_name\n"
				+ "         -D user_name=${F.login} -D email=${F.mail} -force\n"
				+ "  import -source oradb -sql \"SELECT * FROM HR.CDC_USERS WHERE SEQ > :seq ORDER BY SEQ\" -state users -state.column SEQ\n"
				+ "         -state.start 0 -call data -config pdi -item sys_user -op merge -match user_name -D user_name=${F.LOGIN}\n"
				+ "  import -source gg-users -watch 30 -call data -config pdi -item sys_user -op ${= F.$op == 'D' ? 'delete' : 'merge'}\n"
				+ "         -match user_name -match.cache -D user_name=${F.LOGIN} -D email=${F.EMAIL}";
	}

	@Override
	public ShellResult run(ShellOptions options, ShellContext context)
	{
		int watch = options.getInt("watch", 0);
		ShellResult total = ShellResult.NONE;
		truncate(options.nested("call", OWN), context);

		while (true)
		{
			long start = System.currentTimeMillis();
			// a new cycle reads the target again: records changed by others since the last cycle
			context.shared().keySet().removeIf(key -> key.startsWith(DataAction.CACHE));
			ShellResult result = once(options, context);
			// counters only across cycles, so that a long watch does not keep the ids of every row
			total = watch > 0 ? new ShellResult(total.records() + result.records(), total.processed() + result.processed(), total.errors() + result.errors()) : result;

			if (watch <= 0)
			{
				ActionUtility.summary(context, name(), result, start);
				return total;
			}
			if (result.records() > 0) ActionUtility.summary(context, name(), result, start);
			if (result.records() > 0) log.info("import -watch cycle: {} record(s) read, {} processed, {} error(s)", result.records(), result.processed(), result.errors());
			if (!pause(watch * 1000L, context)) break;
		}

		context.out().println(name() + ": stopped");
		log.info("import -watch stopped: {} record(s) read, {} processed, {} error(s) in all cycles", total.records(), total.processed(), total.errors());
		return total;
	}

	/**
	 * Empty the report files of the nested <code>data</code> (<code>-dataout</code>, <code>-errorsout</code>) once at
	 * the start: the nested runs, one per row, add their lines to them.
	 */
	private static void truncate(ShellOptions nested, ShellContext context)
	{
		for (String key : Arrays.asList("dataout", "errorsout"))
		{
			String file = nested.get(key);
			if (file == null) continue;
			try
			{
				Files.write(context.file(file), new byte[0]);
			}
			catch (IOException e)
			{
				throw new UncheckedIOException("Cannot write " + file, e);
			}
		}
	}

	/**
	 * Wait between two cycles of <code>-watch</code>.
	 *
	 * @return <code>false</code> if the command was interrupted (Ctrl-C, SIGTERM)
	 */
	private static boolean pause(long millis, ShellContext context)
	{
		try
		{
			long end = System.currentTimeMillis() + millis;
			while (System.currentTimeMillis() < end)
			{
				if (context.interrupted()) return false;
				Thread.sleep(Math.min(1000L, end - System.currentTimeMillis() + 1));
			}
			return !context.interrupted();
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			return false;
		}
	}

	/**
	 * Read the source once and run the nested action per row. The position of a data source is saved every
	 * <code>-batch</code> rows and at the end, but not after an interruption or an error that stops the import: the
	 * rows since the last save are then read again by the next run.
	 */
	private ShellResult once(ShellOptions options, ShellContext context)
	{
		String call = options.required("call");
		boolean database = options.has("source") && !options.has("file");
		ShellOptions nested = options.nested("call", database ? union(OWN, OWN_SOURCE) : OWN);
		boolean force = options.flag("force");
		int sleep = options.getInt("sleep", 0);
		int batch = Math.max(options.getInt("batch", BATCH), 1);
		int pending = 0;
		boolean interrupted = false;
		String location = database ? options.get("source") : options.get("file");

		ShellResult result = ShellResult.NONE;
		ShellProgress progress = ShellProgress.of(options, context, "import " + location, options.getInt("chunk", ItemQuery.DEFAULT_LIMIT));
		try (SourceReader rows = database ? database(options, context) : Sources.reader(Sources.resolve(context.text(options.required("file")), context), SourceOptions.from(options)))
		{
			log.debug("import: reading {}", location);
			boolean first = true;
			for (List<String> row = rows.next(); row != null; row = rows.next())
			{
				int index = rows.row();
				if (first) log.debug("import: columns {}", rows.header());
				first = false;
				log.trace("import: row {} {}", index, row);
				result = result.plus(new ShellResult(1, 0, 0));
				ShellContext scope = context.with("F", variables(rows.header(), row));
				try
				{
					if (scope.test(options.get("when"))) result = result.plus(context.shell().run(scope, call, nested));
				}
				catch (RuntimeException e)
				{
					result = result.plus(new ShellResult(0, 0, 1));
					if (!force) throw new ShellException("Row " + index + ": " + e.getMessage(), e);

					context.out().println("Error on row " + index + ": " + e.getMessage());
					log.debug("Error on row {}", index, e);
				}

				if (progress != null) progress.update(result);
				if (context.interrupted())
				{
					interrupted = true;
					context.out().println("Interrupted");
					break;
				}
				if (++pending >= batch)
				{
					rows.commit();
					pending = 0;
				}
				if (sleep > 0) Thread.sleep(sleep);
			}

			if (!interrupted) rows.commit();
		}
		catch (IOException e)
		{
			throw new UncheckedIOException("Cannot read " + location + ": " + e.getMessage(), e);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
		}

		return result;
	}

	/**
	 * Open the reader of a data source: the query of <code>-sql</code>, or of <code>-table</code> and
	 * <code>-where</code>, with the state of <code>-state</code>.
	 *
	 * @param options options of the import
	 * @param context context giving the source definition and the variables
	 * @return reader
	 */
	static SourceReader database(ShellOptions options, ShellContext context)
	{
		Map<String, String> definition = context.source(context.text(options.get("source")));
		String type = definition.get("type");
		if (KafkaReader.TYPE.equals(type))
		{
			try
			{
				return KafkaReader.open(definition, context.text(options.get("topic")), options.getInt("limit", 0));
			}
			catch (NoClassDefFoundError e)
			{
				throw new ShellException("Kafka sources need the Kafka client (libs/optional/kafka-clients-*.jar), not in this installation", e);
			}
		}
		if (!JdbcReader.TYPE.equals(type))
		{
			throw new ShellException("Source " + definition.get("name") + " has type '" + type + "'; known: " + JdbcReader.TYPE + ", " + KafkaReader.TYPE);
		}

		String sql = options.get("sql");
		if (sql == null && options.has("table")) sql = JdbcReader.query(context.text(options.get("table")), options.get("where"));
		if (sql == null) throw new ShellException("A data source is read with -sql <query> or -table <table>");

		JdbcReader.State state = null;
		if (options.has("state"))
		{
			String column = options.get("state.column");
			if (column == null) throw new ShellException("-state needs -state.column <column> (the column giving the position)");
			state = new JdbcReader.State(stateFile(context.text(options.get("state")), definition, context), column, options.get("state.start"));
		}

		return new JdbcReader(definition, sql, name -> context.value("${" + name + "}"), state, options.getInt("window", 0), options.getInt("limit", 0));
	}

	/**
	 * Get the state file of a job: a path as given (with a folder or <code>.properties</code>), else
	 * <code>&lt;job&gt;.properties</code> in the <code>state.path</code> of the source (command line:
	 * <code>conf/state</code>), else in the working directory.
	 */
	private static Path stateFile(String job, Map<String, String> definition, ShellContext context)
	{
		if (job.contains("/") || job.contains("\\") || job.endsWith(".properties")) return context.file(job);

		String folder = definition.get("state.path");
		return folder != null ? Paths.get(folder, job + ".properties") : context.file(job + ".properties");
	}

	private static Set<String> union(Set<String> first, Set<String> second)
	{
		Set<String> all = new HashSet<>(first);
		all.addAll(second);
		return all;
	}

	/**
	 * Build the row variable: columns by letter, by number and by header name.
	 *
	 * @param header column names, may be empty
	 * @param row    cell texts
	 * @return row variable
	 */
	static Map<String, Object> variables(List<String> header, List<String> row)
	{
		Map<String, Object> values = new LinkedHashMap<>();
		for (int i = 0; i < row.size(); i++)
		{
			values.put(column(i), row.get(i));
			values.put(String.valueOf(i + 1), row.get(i));
			if (i < header.size() && !header.get(i).isEmpty()) values.put(header.get(i), row.get(i));
		}
		return values;
	}

	/**
	 * Get the letter of a column, as in a spreadsheet: A ... Z, AA, AB, ...
	 *
	 * @param index 0-based column index
	 * @return letters
	 */
	static String column(int index)
	{
		StringBuilder letters = new StringBuilder();
		for (int i = index; i >= 0; i = i / 26 - 1) letters.insert(0, (char) ('A' + i % 26));
		return letters.toString();
	}
}
