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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
				list.add(Criteria.parse(qualification(options.get("where"), context)));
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
		ItemQuery query = options.has("q") ? ItemQuery.nativeQuery(item, qualification(options.get("q"), context)) : ItemQuery.of(item).where(criteria(options, context));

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

	/** Names of the record variables a lookup cannot take */
	private static final Set<String> RESERVED = new LinkedHashSet<>(List.of("S", "T", "F", "R", "cache"));

	/** Default size of the lookup cache: results kept per command, the least recently used ones dropped first */
	public static final int LOOKUP_CACHE_SIZE = 1000;

	/** Key of the lookup cache in {@link ShellContext#shared()} */
	private static final String LOOKUP_CACHE = "lookup.cache";

	/**
	 * Resolve a query template with the markers of <a href="https://github.com/stefandmn/AREasy">AREasy</a>, so that
	 * the quotes need no escaping on the command line: <code>|field|</code> gives <code>'field'</code> and
	 * <code>||value||</code> gives <code>"value"</code> (a double quote of the value doubled), e.g.
	 * <code>|200000003| = ||${A}|| AND |7| = 1</code>. Templates (<code>${...}</code>) are resolved inside and outside
	 * the markers; a <code>|</code> inside a template is not a marker. OR is written <code>OR</code>, not <code>||</code>.
	 *
	 * @param template query template, <code>null</code> for none
	 * @param context  context resolving the templates
	 * @return query, <code>null</code> for none
	 * @throws ShellException if a marker is not closed
	 */
	public static String qualification(String template, ShellContext context)
	{
		if (template == null || template.indexOf('|') < 0) return context.text(template);

		StringBuilder query = new StringBuilder();
		StringBuilder plain = new StringBuilder();
		int i = 0;
		while (i < template.length())
		{
			if (template.startsWith("${", i))
			{
				int end = placeholderEnd(template, i);
				plain.append(template, i, end + 1);
				i = end + 1;
				continue;
			}
			if (template.charAt(i) != '|')
			{
				plain.append(template.charAt(i++));
				continue;
			}

			String text = context.text(plain.toString());
			if (text != null) query.append(text);
			plain.setLength(0);

			boolean value = template.startsWith("||", i);
			int open = i + (value ? 2 : 1);
			int close = markerEnd(template, open, value ? "||" : "|");
			if (close < 0) throw new ShellException("Marker " + (value ? "||" : "|") + " not closed in '" + template + "'");

			String inner = context.text(template.substring(open, close));
			if (value) query.append('"').append(inner != null ? inner.replace("\"", "\"\"") : "").append('"');
			else query.append('\'').append(inner != null ? inner : "").append('\'');
			i = close + (value ? 2 : 1);
		}

		String text = context.text(plain.toString());
		if (text != null) query.append(text);

		return query.length() == 0 ? null : query.toString();
	}

	private static int markerEnd(String template, int from, String marker)
	{
		int i = from;
		while (i < template.length())
		{
			if (template.startsWith("${", i)) i = placeholderEnd(template, i) + 1;
			else if (template.startsWith(marker, i)) return i;
			else i++;
		}
		return -1;
	}

	private static int placeholderEnd(String template, int start)
	{
		int depth = 0;
		for (int i = start + 2; i < template.length(); i++)
		{
			char c = template.charAt(i);
			if (c == '{') depth++;
			else if (c == '}')
			{
				if (depth == 0) return i;
				depth--;
			}
		}
		throw new ShellException("Missing '}' in '" + template + "'");
	}

	/**
	 * Run the named lookups (<code>-lookup.&lt;key&gt;.item</code>, <code>.q</code>, <code>.config</code>,
	 * <code>.select</code>, <code>.cache</code>, <code>.required</code>, <code>.when</code>: JEXL condition, no search
	 * when false; cache size <code>-lookup.cache.size</code>,
	 * see {@link #lookupCache}), as the <code>@[...]</code> lookups of
	 * AREasy: one search per lookup, its first record kept as the variable <code>key</code>, so that its fields are read
	 * by name or id anywhere after (<code>${pct.$id}</code>, <code>${pct.179}</code>). A lookup may use the lookups
	 * defined before it. With <code>perRecord</code> only the lookups using the source record (<code>S.</code>) run,
	 * else only the others.
	 *
	 * @param options   options
	 * @param context   context
	 * @param perRecord <code>true</code> for the lookups using <code>S</code>
	 * @return context with the lookup variables
	 * @throws ShellException for a wrong lookup, or nothing found for a required one
	 */
	public static ShellContext lookups(ShellOptions options, ShellContext context, boolean perRecord)
	{
		Set<String> keys = new LinkedHashSet<>();
		for (String key : options.keys())
		{
			if (!key.startsWith("lookup.") || key.startsWith("lookup.cache.")) continue;
			int dot = key.indexOf('.', "lookup.".length());
			if (dot < 0) throw new ShellException("Lookup option -" + key + ": expected -lookup.<key>.item|q|config|select|cache|required");
			keys.add(key.substring("lookup.".length(), dot));
		}

		Set<String> each = new LinkedHashSet<>();
		List<String> ordered = order(options, keys, each);

		ShellContext scope = context;
		for (String key : ordered)
		{
			String prefix = "lookup." + key + ".";
			String q = options.get(prefix + "q");
			String when = options.get(prefix + "when");
			if (each.contains(key) != perRecord) continue;

			// a condition on the values (e.g. the login is given): else no search, the lookup values are empty
			if (when != null && !scope.test(when))
			{
				log(key, options.get(prefix + "item"), "skipped by .when", null, false);
				scope = scope.with(key, new java.util.HashMap<String, Object>());
				continue;
			}

			String conn = options.has(prefix + "config") ? scope.text(options.get(prefix + "config")) : null;
			Connector connector = conn != null ? scope.connector(conn) : connector(options, scope);
			String name = scope.text(options.get(prefix + "item"));
			String query = qualification(q, scope);

			String cacheKey = "lookup\u0001" + connector.name() + "\u0001" + name + "\u0001" + query;
			Map<String, Object> cache = options.flag(prefix + "cache") ? lookupCache(options, scope) : null;
			Object cached = cache != null ? cache.get(cacheKey) : null;
			CoreItem found;
			if (cached != null) found = cached instanceof CoreItem ? (CoreItem) cached : null;
			else
			{
				ItemQuery read = ItemQuery.nativeQuery(name, query).limit(1).withKeys();
				List<String> select = options.getList(prefix + "select");
				if (!select.isEmpty()) read.select(select.toArray(new String[0]));
				List<CoreItem> items = connector.search(read).items();
				found = items.isEmpty() ? null : items.get(0);
				if (cache != null) cache.put(cacheKey, found != null ? found : Boolean.FALSE);
			}

			log(key, name, query, found, cached != null);
			if (found == null && options.flag(prefix + "required")) throw new ShellException("Lookup '" + key + "': nothing found in " + name + " for " + query);

			scope = found != null ? scope.withRecord(key, found) : scope.with(key, new java.util.HashMap<String, Object>());
		}

		return scope;
	}

	/**
	 * Order the lookups so that a lookup using the values of another one (<code>${grp.name}</code> in its query,
	 * <code>grp.name</code> in its condition) comes after it, e.g. the name of a group read on the source, then its id
	 * on the target. A lookup is done for every record when it uses the record (<code>S.</code>) or a lookup done for
	 * every record.
	 *
	 * @param options options
	 * @param keys    lookup names, in the order given
	 * @param each    filled with the lookups done for every record
	 * @return lookup names in the order to run them
	 */
	private static List<String> order(ShellOptions options, Set<String> keys, Set<String> each)
	{
		Map<String, Set<String>> needs = new java.util.LinkedHashMap<>();
		for (String key : keys)
		{
			String prefix = "lookup." + key + ".";
			if (RESERVED.contains(key)) throw new ShellException("Lookup name '" + key + "' is reserved (S, T, F, R, cache)");
			if (options.get(prefix + "q") == null || !options.has(prefix + "item")) throw new ShellException("Lookup '" + key + "' needs -" + prefix + "item and -" + prefix + "q");

			String text = options.get(prefix + "q") + " " + options.get(prefix + "when", "") + " " + options.get(prefix + "item") + " " + options.get(prefix + "config", "");
			if (text.contains("S.") || text.contains("S[")) each.add(key);

			Set<String> used = new LinkedHashSet<>();
			for (String other : keys)
			{
				if (!other.equals(key) && java.util.regex.Pattern.compile("(^|[^A-Za-z0-9_$])" + java.util.regex.Pattern.quote(other) + "[.\\[]").matcher(text).find()) used.add(other);
			}
			needs.put(key, used);
		}

		List<String> ordered = new ArrayList<>();
		while (ordered.size() < keys.size())
		{
			boolean added = false;
			for (Map.Entry<String, Set<String>> lookup : needs.entrySet())
			{
				if (ordered.contains(lookup.getKey()) || !ordered.containsAll(lookup.getValue())) continue;
				for (String used : lookup.getValue())
				{
					if (each.contains(used)) each.add(lookup.getKey());
				}
				ordered.add(lookup.getKey());
				added = true;
			}
			if (!added)
			{
				List<String> left = new ArrayList<>(keys);
				left.removeAll(ordered);
				throw new ShellException("Lookups using each other: " + String.join(", ", left));
			}
		}
		return ordered;
	}

	/**
	 * Get the cache of the lookups of a command: the results of the last <code>-lookup.cache.size</code> queries
	 * (default {@value #LOOKUP_CACHE_SIZE}), shared by all the lookups; when full, the least recently used result is
	 * dropped (LRU). Its size is set by the first lookup of the command.
	 */
	@SuppressWarnings("unchecked")
	private static Map<String, Object> lookupCache(ShellOptions options, ShellContext context)
	{
		synchronized (context.shared())
		{
			Object cache = context.shared().get(LOOKUP_CACHE);
			if (cache == null)
			{
				int size = Math.max(options.getInt(LOOKUP_CACHE + ".size", LOOKUP_CACHE_SIZE), 1);
				cache = java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<String, Object>(16, 0.75f, true)
				{
					private static final long serialVersionUID = 1L;

					@Override
					protected boolean removeEldestEntry(Map.Entry<String, Object> eldest)
					{
						return size() > size;
					}
				});
				context.shared().put(LOOKUP_CACHE, cache);
			}
			return (Map<String, Object>) cache;
		}
	}

	private static void log(String key, String item, String query, CoreItem found, boolean cached)
	{
		org.slf4j.LoggerFactory.getLogger(ActionUtility.class).debug("lookup {}: {} {} -> {}{}", key, item, query, found != null ? found.getId() : "nothing",
				cached ? " (cache)" : "");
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

	/**
	 * Get a console writing to another one with a prefix at the start of every line (<code>[job]</code>,
	 * <code>[step]</code>); closing it writes an unfinished line, the target stays open.
	 *
	 * @param target console written to
	 * @param prefix prefix of every line
	 * @return console
	 */
	static java.io.PrintStream prefixed(java.io.PrintStream target, String prefix)
	{
		return new java.io.PrintStream(new PrefixOut(target, prefix), true, java.nio.charset.StandardCharsets.UTF_8);
	}

	/**
	 * Console of a job or a flow step: every line (but an empty one) starts with a prefix, and is written in one piece, so that the
	 * lines of jobs running at the same time do not mix.
	 */
	private static final class PrefixOut extends java.io.OutputStream
	{
		private final java.io.PrintStream target;
		private final String prefix;
		private final java.io.ByteArrayOutputStream line = new java.io.ByteArrayOutputStream();

		PrefixOut(java.io.PrintStream target, String prefix)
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
			String text = new String(line.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
			line.reset();
			synchronized (target)
			{
				target.print(text.trim().isEmpty() ? text : prefix + text);
				target.flush();
			}
		}
	}

	/**
	 * Get the end of a line of a job or a step that is done: its counters and time (<code>: 3 read, 3 processed,
	 * 0 error(s), 1s</code>), only the time for an action without records (info, list, version, ...).
	 *
	 * @param result result of the action
	 * @param start  start time (milliseconds)
	 * @return text
	 */
	static String counters(ShellResult result, long start)
	{
		long seconds = (System.currentTimeMillis() - start) / 1000;
		if (result.records() == 0 && result.processed() == 0 && result.errors() == 0) return ", " + seconds + "s";

		return ": " + result.records() + " read, " + result.processed() + " processed, " + result.errors() + " error(s), " + seconds + "s";
	}
}
