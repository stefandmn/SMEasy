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

import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.model.Currency;
import org.smeasy.core.api.query.Criteria;
import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.core.api.query.SysAttr;
import org.smeasy.core.api.Connector;
import org.smeasy.shell.ShellContext;
import org.smeasy.shell.ShellException;
import org.smeasy.shell.ShellOptions;
import org.smeasy.shell.ShellResult;

import java.io.PrintStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Helpers shared by the built-in actions: queries from options, values as text, tables and summaries.
 */
public final class ActionUtility
{
	/** Options identifying items: <code>q</code> (native query) and <code>Q attr=value</code> (criteria). */
	public static final String QUERY_HELP = ""
			+ "  -q <query>          native query of the platform (encoded query, AR qualification)\n"
			+ "  -Q <attr=value>     criterion attr = value (repeatable, all must hold; NULL for an empty value)\n"
			+ "  -where <criteria>   criteria in pseudo-SQL, the same on every platform, e.g.\n"
			+ "                      'active' = true AND ('priority' = 1 OR 'priority' = 2) AND '$createdOn' > \"2026-01-01\"\n"
			+ "                      operators = != < <= > >= LIKE \"%x%\" IN (a, b) BETWEEN a AND b IS [NOT] NULL, AND OR NOT ( )\n";

	private ActionUtility()
	{
        //nothing to do here
	}

	/**
	 * Get the connector of an action: the value of <code>-config</code> (a template is resolved), else the default
	 * connector ({@link ShellContext#defaultConnector()}).
	 *
	 * @param options options
	 * @param context context
	 * @return connector
	 * @throws ShellException if no connector is given and there is no default one, or the connector is unknown
	 */
	public static Connector connector(ShellOptions options, ShellContext context)
	{
		String name = options.has("config") ? context.text(options.get("config")) : context.defaultConnector();
		if (name == null || name.trim().isEmpty()) throw new ShellException("No connector: give -config <conn>; known: " + context.connectorNames());

		return context.connector(name.trim());
	}

	/**
	 * Build the criteria of the <code>Q</code> options.
	 *
	 * @param options options
	 * @param context context resolving the values
	 * @return criteria, <code>null</code> if there is none
	 */
	public static Criteria criteria(ShellOptions options, ShellContext context)
	{
		List<Criteria> list = new ArrayList<>();
		for (Map.Entry<String, String> pair : options.pairs("Q.").entrySet())
		{
			Object value = context.value(pair.getValue());
			list.add(value == null ? Criteria.isEmpty(pair.getKey()) : Criteria.eq(pair.getKey(), value));
		}

		if (options.has("where"))
		{
			try
			{
				list.add(Criteria.parse(context.text(options.get("where"))));
			}
			catch (IllegalArgumentException e)
			{
				throw new ShellException(e.getMessage());
			}
		}

		if (list.isEmpty()) return null;
		return list.size() == 1 ? list.get(0) : Criteria.and(list.toArray(new Criteria[0]));
	}

	/**
	 * Build a query from the options <code>q</code>, <code>Q</code>, <code>select</code>, <code>sort</code>,
	 * <code>limit</code>, <code>offset</code>, <code>total</code> and <code>attachments</code>.
	 *
	 * @param item         item type
	 * @param options      options
	 * @param context      context resolving the values
	 * @param defaultLimit limit when <code>-limit</code> is absent
	 * @return query
	 */
	public static ItemQuery query(String item, ShellOptions options, ShellContext context, int defaultLimit)
	{
		ItemQuery query = options.has("q") ? ItemQuery.nativeQuery(item, context.text(options.get("q"))) : ItemQuery.of(item).where(criteria(options, context));

		List<String> select = options.getList("select");
		if (!select.isEmpty()) query.select(select.toArray(new String[0]));

        for (String sort : options.getList("sort"))
		{
			if (sort.startsWith("-")) query.orderByDesc(sort.substring(1));
			else query.orderBy(sort);
		}

		query.limit(options.getInt("limit", defaultLimit)).offset(options.getInt("offset", 0));

        if (options.flag("total")) query.withTotal();
		if (options.flag("attachments")) query.withAttachments();

        query.withKeys();

		return query;
	}

	/**
	 * Get a value as text: dates in ISO 8601, currencies as <code>amount code</code>, no value as an empty text.
	 *
	 * @param value value
	 * @return text
	 */
	public static String text(Object value)
	{
		if (value == null) return "";
		if (value instanceof BigDecimal) return ((BigDecimal) value).toPlainString();

        if (value instanceof Currency)
		{
			Currency currency = (Currency) value;
			return currency.amount().toPlainString() + (currency.code() != null ? " " + currency.code() : "");
		}

		return String.valueOf(value);
	}

	/**
	 * Get a value of an item: an attribute or a core attribute (<code>$id</code>, <code>$createdOn</code>, ...).
	 *
	 * @param item      item
	 * @param attribute attribute
	 * @return value
	 */
	public static Object value(CoreItem item, String attribute)
	{
		SysAttr core = SysAttr.fromAttribute(attribute);

        if (core == null)
		{
			if (attribute.equals("$display")) return item.getDisplayKey();
			if (attribute.startsWith("$linked.")) return item.getLinkedKey(attribute.substring("$linked.".length()));
			return item.get(attribute);
		}

		switch (core)
		{
			case ID:
				return item.getId();
			case CREATED_ON:
				return item.getCreatedOn();
			case CREATED_BY:
				return item.getCreatedBy();
			case MODIFIED_ON:
				return item.getModifiedOn();
			default:
				return item.getModifiedBy();
		}
	}

	/**
	 * Print a table with aligned columns (cells longer than 60 characters are cut).
	 *
	 * @param out    output
	 * @param header column names
	 * @param rows   rows
	 */
	public static void table(PrintStream out, List<String> header, List<List<String>> rows)
	{
		int[] widths = new int[header.size()];

        for (int i = 0; i < header.size(); i++) widths[i] = header.get(i).length();

        for (List<String> row : rows)
		{
			for (int i = 0; i < row.size() && i < widths.length; i++) widths[i] = Math.max(widths[i], cut(row.get(i)).length());
		}

		out.println(line(header, widths));
		StringBuilder rule = new StringBuilder();

        for (int i = 0; i < widths.length; i++) rule.append(i > 0 ? "-+-" : "").append("-".repeat(widths[i]));

        out.println(rule);

        for (List<String> row : rows) out.println(line(row, widths));
	}

	private static String cut(String text)
	{
		String single = text == null ? "" : text.replace('\n', ' ').replace('\r', ' ');
		return single.length() > 60 ? single.substring(0, 57) + "..." : single;
	}

	private static String line(List<String> cells, int[] widths)
	{
		StringBuilder line = new StringBuilder();

		for (int i = 0; i < widths.length; i++)
		{
			String cell = i < cells.size() ? cut(cells.get(i)) : "";
			if (i > 0) line.append(" | ");
			line.append(cell);
			if (i < widths.length - 1) line.append(" ".repeat(widths[i] - cell.length()));
		}

		return line.toString();
	}

	/**
	 * Print the summary of a top-level command.
	 *
	 * @param context context
	 * @param action  action name
	 * @param result  counters
	 * @param start   start time ({@link System#currentTimeMillis()})
	 */
	public static void summary(ShellContext context, String action, ShellResult result, long start)
	{
		if (context.isNested()) return;

		long millis = System.currentTimeMillis() - start;
		context.out().println(action + ": " + result.records() + " record(s) read, " +
                result.processed() + " processed, " + result.errors()
				+ " error(s), " + String.format("%d.%03ds", millis / 1000, millis % 1000));
	}
}
