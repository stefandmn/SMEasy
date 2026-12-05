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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smeasy.core.api.Connector;
import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.core.api.schema.AttributeDefinition;
import org.smeasy.core.api.schema.AttributeType;
import org.smeasy.shell.ShellAction;
import org.smeasy.shell.ShellContext;
import org.smeasy.shell.ShellOptions;
import org.smeasy.shell.ShellProgress;
import org.smeasy.shell.ShellResult;
import org.smeasy.shell.sources.SourceOptions;
import org.smeasy.shell.sources.SourceWriter;
import org.smeasy.shell.sources.Sources;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.stream.Stream;

/**
 * <code>export</code>: matching items to a data file.
 */
public final class ExportAction implements ShellAction
{
	private static final Logger log = LoggerFactory.getLogger(ExportAction.class);

	@Override
	public String name()
	{
		return "export";
	}

	@Override
	public String description()
	{
		return "Export matching items to a file (csv, tsv, json, xlsx)";
	}

	@Override
	public String usage()
	{
		return "export <item> -file <file> [-config <conn>] [-q <query> | -Q attr=value ... | -where <criteria>] [-select a,b] [-sort a,-b] [-limit n]\n"
				+ "  -file <file>        output; type from the extension or -type csv|tsv|txt|json|xlsx\n"
				+ ActionUtility.QUERY_HELP
				+ "  -select <a,b>       columns after $id (default: all attributes except attachments)\n"
				+ "  -sort <a,-b>        sort; -limit <n> maximum number of items (default: all)\n"
				+ "  -separator <c>      separator of text files\n"
				+ "  -progress           print a progress line every -chunk records (read, processed, outcomes, errors, time, rate);\n                      -progress.every <n> for another interval\n"
				+ "Examples: export incident -file open.csv -Q active=true   (default connector)\n"
				+ "          export incident -file open.xlsx -config pdi -Q active=true -select number,short_description,priority";
	}

	@Override
	public ShellResult run(ShellOptions options, ShellContext context)
	{
		long start = System.currentTimeMillis();
		String item = DescribeAction.required(options, context, 0, "item");
		Connector connector = ActionUtility.connector(options, context);
		Path file = context.file(context.text(options.required("file")));
		try
		{
			// the folder is created when missing (e.g. exports/ of a job file)
			if (file.getParent() != null) java.nio.file.Files.createDirectories(file.getParent());
		}
		catch (IOException e)
		{
			throw new UncheckedIOException("Cannot write " + file + ": " + e.getMessage(), e);
		}
		List<String> columns = new ArrayList<>(options.getList("select"));

		if (columns.isEmpty())
		{
			for (AttributeDefinition definition : connector.describe(item).attributes())
			{
				if (definition.type() != AttributeType.ATTACHMENT) columns.add(definition.name());
			}
		}

		List<String> header = new ArrayList<>();
		header.add("$id");
		header.addAll(columns);

		ItemQuery query = ActionUtility.query(item, options, context, ItemQuery.DEFAULT_LIMIT).offset(0).select(columns.toArray(new String[0]));
		int limit = options.getInt("limit", 0);

		log.debug("export {}: columns {} to {}", item, header, file);
		long count = 0;
		ShellProgress progress = ShellProgress.of(options, context, "export " + item, options.getInt("chunk", ItemQuery.DEFAULT_LIMIT));
		try (SourceWriter out = Sources.writer(file, header, new SourceOptions(options.get("type"), false, options.get("separator"), null, null, null, 0, 0)); Stream<CoreItem> items = connector.stream(query))
		{
			Iterator<CoreItem> next = items.iterator();
			while (next.hasNext() && (limit == 0 || count < limit) && !context.interrupted())
			{
				CoreItem found = next.next();
				List<Object> row = new ArrayList<>();
				row.add(found.getId());

                for (String column : columns) row.add(cell(ActionUtility.value(found, column)));

                out.write(row);
				log.trace("export {}: row {} {}", item, count + 1, row);
				count++;
				if (progress != null) progress.update(new ShellResult(count, count, 0));
			}
		}
		catch (IOException e)
		{
			throw new UncheckedIOException("Cannot write " + file + ": " + e.getMessage(), e);
		}

		context.out().println(count + " item(s) written to " + file);
		ShellResult result = new ShellResult(count, count, 0).with("file", file.toString());
		ActionUtility.summary(context, name(), result, start);

        return result;
	}

	private static Object cell(Object value)
	{
		if (value == null || value instanceof Number || value instanceof Boolean) return value instanceof Double || value instanceof Float ? new BigDecimal(value.toString()) : value;

        return ActionUtility.text(value);
	}
}
