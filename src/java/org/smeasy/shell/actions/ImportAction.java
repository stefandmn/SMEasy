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
import org.smeasy.shell.sources.SourceOptions;
import org.smeasy.shell.sources.SourceReader;
import org.smeasy.shell.sources.Sources;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * <code>import</code>: reads a data file row by row and runs a nested action per row. The row is the variable <code>F</code>: columns by letter (<code>${A}</code>), by number
 * (<code>${1}</code>) and, with <code>-header</code>, by name (<code>${F.Name}</code>).
 * <p>
 * The nested action gets the options of the import that the import does not use itself, overridden by the
 * <code>call.*</code> options, so the common case needs no prefix:
 * <code>import -file a.csv -call data -config pdi -item incident -op create -D short_description=${A}</code>.
 */
public final class ImportAction implements ShellAction
{
	private static final Logger LOG = LoggerFactory.getLogger(ImportAction.class);

	private static final Set<String> OWN = new HashSet<>(Arrays.asList("file", "type", "header", "separator", "charset", "sheet", "path", "skip",
			"limit", "when", "sleep", "call"));

	@Override
	public String name()
	{
		return "import";
	}

	@Override
	public String description()
	{
		return "Run a nested action for every row of a file, URL or connector API (csv, tsv, xml, json, xls, xlsx)";
	}

	@Override
	public String usage()
	{
		return "import -file <file> -call <action> [options of the nested action]\n"
				+ "  -file <source>      file, URL http(s)://..., or connector API <conn>:/path?query (e.g. pdi:/api/now/table/incident)\n"
				+ "  -type <type>        csv|tsv|txt|xml|json|xls|xlsx (default: extension, else content type)\n"
				+ "  -path <a.b>         JSON: dotted path of the record array (default: the document or its first array)\n"
				+ "  -header             the first row holds the column names (${F.Name})\n"
				+ "  -separator <c>      separator of text files (default ',' / tab for tsv); -charset <name> (default UTF-8)\n"
				+ "  -sheet <name|n>     sheet of an Excel file (default: the first)\n"
				+ "  -skip <n>           skip the first n data rows; -limit <n> rows to process (empty rows are ignored)\n"
				+ "  -when <jexl>        condition on the row (F), e.g. F.B != ''\n"
				+ "  -call <action>      nested action, usually data; its options: unprefixed or call.<option>\n"
				+ "  -force              continue after an error; -sleep <ms> pause between rows\n"
				+ "Variables: ${A}, ${B}, ... (columns), ${1}, ${2}, ... (column numbers), ${F.Name} (with -header)\n"
				+ "Example:\n"
				+ "  import -file users.csv -header -call data -config pdi -item sys_user -op merge -match user_name\n"
				+ "         -D user_name=${F.login} -D email=${F.mail} -force";
	}

	@Override
	public ShellResult run(ShellOptions options, ShellContext context)
	{
		long start = System.currentTimeMillis();
		String call = options.required("call");
		ShellOptions nested = options.nested("call", OWN);
		boolean force = options.flag("force");
		int sleep = options.getInt("sleep", 0);

		ShellResult result = ShellResult.NONE;
		try (SourceReader rows = Sources.reader(Sources.resolve(context.text(options.required("file")), context), SourceOptions.from(options)))
		{
			for (List<String> row = rows.next(); row != null; row = rows.next())
			{
				int index = rows.row();
				if (context.interrupted())
				{
					context.out().println("Interrupted");
					break;
				}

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
					LOG.debug("Error on row {}", index, e);
				}

				if (sleep > 0) Thread.sleep(sleep);
			}
		}
		catch (IOException e)
		{
			throw new UncheckedIOException("Cannot read " + options.get("file") + ": " + e.getMessage(), e);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
		}

		ActionUtility.summary(context, name(), result, start);
		return result;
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
