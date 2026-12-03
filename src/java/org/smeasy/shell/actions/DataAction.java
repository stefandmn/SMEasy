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

import org.smeasy.core.api.Connector;
import org.smeasy.core.api.model.Attribute;
import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.query.Criteria;
import org.smeasy.core.api.query.ItemPage;
import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.core.api.query.SysAttr;
import org.smeasy.core.api.schema.AttributeDefinition;
import org.smeasy.core.api.schema.AttributeType;
import org.smeasy.core.api.schema.ItemType;
import org.smeasy.shell.ShellAction;
import org.smeasy.shell.ShellContext;
import org.smeasy.shell.ShellException;
import org.smeasy.shell.ShellOptions;
import org.smeasy.shell.ShellProgress;
import org.smeasy.shell.ShellResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * <code>data</code>: data transactions on one item type.
 * <ol>
 * 	<li>source records: none (one operation from the <code>-D</code> values), one by <code>-id</code>, or all the
 * 	matches of <code>-q</code> / <code>-Q</code>, read in chunks from the target connector or from another one
 * 	(<code>-source</code>, <code>-source.item</code>: migration between two instances);</li>
 * 	<li>for each source record (variable <code>S</code>): the target record is the source record itself (same
 * 	connector and item), or the one found with <code>-match</code> on the target (variable <code>T</code>);</li>
 * 	<li>the record to write (variable <code>R</code>) gets the source values (migration, unless <code>-nocopy</code>),
 * 	the <code>-D</code> values (templates) and the <code>-transform</code> script, if <code>-when</code> holds;</li>
 * 	<li>the operation: <code>create</code>, <code>update</code>, <code>delete</code>, <code>merge</code> (alias
 * 	<code>migrate</code>) or <code>validate</code> (report only); or, with <code>-call</code>, a nested action per
 * 	source record (a cursor).</li>
 * </ol>
 */
public final class DataAction implements ShellAction
{
	private static final Logger log = LoggerFactory.getLogger(DataAction.class);

	/** Options used by this action (not inherited by a nested action). */
	static final Set<String> OWN = new HashSet<>(Arrays.asList("op", "id", "q", "Q", "where", "D", "source", "match", "select", "limit", "chunk",
			"keys", "nocopy", "when", "transform", "call", "createifnotexist", "updateifexists", "identifiedonly", "firstmatch", "report",
			"dataout", "errorsout", "display", "separator", "sleep", "progress"));

	/** Prefix of the <code>-match.cache</code> indexes in {@link ShellContext#shared()} */
	static final String CACHE = "data.match|";

	@Override
	public String name()
	{
		return "data";
	}

	@Override
	public String description()
	{
		return "Create, update, delete, merge or validate records; cursor and migration between instances";
	}

	@Override
	public String usage()
	{
		return "data [-config <conn>] -item <item> -op create|update|delete|merge|migrate|validate [options]\n"
				+ "data [-config <conn>] -item <item> -call <action> [call.<option> ...]          (cursor)\n"
				+ "Source records (variable S):\n"
				+ "  -id <id>            one record\n"
				+ ActionUtility.QUERY_HELP
				+ "  -source <conn>      read the source records from another connector (migration); -source.item <item>\n"
				+ "  -select <a,b>       attributes read from the source (default: all)\n"
				+ "  -limit <n>          maximum number of source records; -chunk <n> page size (default 100)\n"
				+ "  -identifiedonly     do nothing when no source record is found (default: one operation with S empty)\n"
				+ "Target record (variable T):\n"
				+ "  -match <a,b>        find the target record by these attributes (values from S, else from -D)\n"
				+ "  -match.q <query>    find the target record by a native query (templates allowed)\n"
				+ "  -firstmatch         take the first target when several match (default: error)\n"
				+ "  -match.cache        read the target records once (attributes of -match, -D and -match.select a,b) and find\n"
				+ "                      them in memory: one request per changed record instead of a search per record\n"
				+ "Values (record R):\n"
				+ "  -D <attr=value>     value to write (repeatable); templates ${S.attr}, ${T.attr}, ${A}, ${= jexl}; NULL clears\n"
				+ "  -nocopy             do not copy the source values when the source is another connector or item\n"
				+ "  -when <jexl>        condition on S, T (and F in an import); the record is skipped when false\n"
				+ "  -transform <jexl>   script changing R before the write, e.g. R.set('state', S.state == '1' ? '2' : S.state)\n"
				+ "Operation:\n"
				+ "  -op create          create R (skipped if it exists, unless -updateifexists)\n"
				+ "  -op update          update R (skipped if it does not exist, unless -createifnotexist)\n"
				+ "  -op delete          delete R when it exists\n"
				+ "  -op merge|migrate   update R when it exists, else merge on -keys a,b, else create\n"
				+ "  -op validate        report 'on' (target exists) or 'off' per source record; -display on|off|all\n"
				+ "  -op skip            do nothing (useful in a template: -op '${= F.OP == \"X\" ? \"skip\" : \"merge\"}')\n"
				+ "  The operation is a template: -op '${= F.OP_TYPE == \"D\" ? \"delete\" : \"merge\"}'\n"
				+ "  Unchanged values are not sent; a record without changes is not written\n"
				+ "  -call <action>      run a nested action per source record, with the call.* options\n"
				+ "Execution:\n"
				+ "  -force              continue after an error; -sleep <ms> pause between records\n"
				+ "  -report             print one line per processed record; -dataout <file> / -errorsout <file> write them\n"
				+ "Examples:\n"
				+ "  data -config demo -item incident -op update -Q active=true -Q priority=5 -D urgency=3 -report\n"
				+ "  data -config prod -item incident -source test -match correlation_id -op merge -keys correlation_id -D correlation_id=${S.$id}\n"
				+ "  data -config demo -item incident -Q active=true -call data -call.item task -call.op create -call.D parent=${S.$id}";
	}

	@Override
	public ShellResult run(ShellOptions options, ShellContext context)
	{
		long start = System.currentTimeMillis();
		Run run = new Run(options, context);
		try
		{
			run.execute();
		}
		finally
		{
			run.close();
		}

		ActionUtility.summary(context, name(), run.result, start);
		return run.result;
	}

	/**
	 * One execution of the action.
	 */
	private static final class Run
	{
		private final ShellOptions options;
		private final ShellContext context;
		private final Connector target;
		private final String item;
		private final Connector source;
		private final String sourceItem;
		private final String op;
		private final String call;
		private final boolean force;
		private final PrintWriter dataOut;
		private final PrintWriter errorsOut;
		private ItemType targetType;
		private Map<String, List<CoreItem>> index;
		private final ShellProgress progress;
		private ShellResult result = ShellResult.NONE;

		Run(ShellOptions options, ShellContext context)
		{
			this.options = options;
			this.context = context;
			this.target = ActionUtility.connector(options, context);
			this.item = context.text(options.required("item"));
			this.source = options.has("source") ? context.connector(context.text(options.get("source"))) : target;
			this.sourceItem = context.text(options.get("source.item", item));
			// a template, so that the operation may come from the row: -op '${= F.OP_TYPE == "D" ? "delete" : "merge"}'
			this.op = options.has("op") ? context.text(options.get("op")) : null;
			this.call = options.get("call");
			this.force = options.flag("force");

			if (op == null && call == null) throw new ShellException("Option -op or -call is required");
			if (op == null && options.has("op")) throw new ShellException("The operation " + options.get("op") + " gives no value");
			if (op != null && !Arrays.asList("create", "update", "delete", "merge", "migrate", "validate", "skip").contains(op))
			{
				throw new ShellException("Unknown operation '" + op + "' (create, update, delete, merge, migrate, validate, skip)");
			}

			this.progress = ShellProgress.of(options, context, "data " + item, options.getInt("chunk", ItemQuery.DEFAULT_LIMIT));
			this.dataOut = writer(options.get("dataout"));
			this.errorsOut = writer(options.get("errorsout"));
		}

		private PrintWriter writer(String file)
		{
			if (file == null) return null;
			try
			{
				// a nested data (one run per row of an import or per record of a cursor) adds to the file of its parent run
				if (context.isNested())
				{
					return new PrintWriter(Files.newBufferedWriter(context.file(file), StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND));
				}
				return new PrintWriter(Files.newBufferedWriter(context.file(file), StandardCharsets.UTF_8));
			}
			catch (IOException e)
			{
				throw new UncheckedIOException("Cannot write " + file, e);
			}
		}

		void close()
		{
			if (dataOut != null) dataOut.close();
			if (errorsOut != null) errorsOut.close();
		}

		void execute()
		{
			boolean identified = options.has("id") || options.has("q") || !options.pairs("Q.").isEmpty() || options.has("where") || options.has("source");
			Iterator<CoreItem> records = identified ? records() : Collections.<CoreItem>emptyIterator();
			int sleep = options.getInt("sleep", 0);

			if (!records.hasNext())
			{
				if (!identified || !options.flag("identifiedonly")) safely(null);
				return;
			}

			while (records.hasNext())
			{
				if (context.interrupted())
				{
					context.out().println("Interrupted");
					return;
				}

				safely(records.next());
				if (progress != null) progress.update(result);
				if (sleep > 0 && records.hasNext()) pause(sleep);
			}
		}

		private void pause(int millis)
		{
			try
			{
				Thread.sleep(millis);
			}
			catch (InterruptedException e)
			{
				Thread.currentThread().interrupt();
			}
		}

		private void safely(CoreItem record)
		{
			if (record != null) result = result.plus(new ShellResult(1, 0, 0));
			try
			{
				if (call != null) cursor(record);
				else process(record);
			}
			catch (RuntimeException e)
			{
				result = result.plus(new ShellResult(0, 0, 1));
				String id = record != null ? record.getId() : "-";
				if (errorsOut != null) errorsOut.println(id + "\t" + e.getMessage());
				if (!force) throw e;

				context.out().println("Error on record " + id + ": " + e.getMessage());
				log.debug("Error on record {}", id, e);
			}
		}

		private void cursor(CoreItem record)
		{
			ShellContext nested = record != null ? context.withRecord("S", record) : context;
			if (options.has("match") || options.has("match.q")) nested = nested.withRecord("T", match(record, nested));
			if (!nested.test(options.get("when"))) return;

			result = result.plus(context.shell().run(nested, call, options.nested("call", OWN)));
		}

		private void process(CoreItem record)
		{
			// without a source record of its own, a nested action keeps the S and T of its parent
			ShellContext scope = record != null ? context.withRecord("S", record) : context;

			CoreItem existing = null;
			if (options.has("match") || options.has("match.q")) existing = match(record, scope);
			else if (record != null && source == target && sourceItem.equals(item)) existing = record;
			if (existing != null || record != null) scope = scope.withRecord("T", existing);

			if (!scope.test(options.get("when")))
			{
				log.debug("Record {} skipped by -when", record != null ? record.getId() : null);
				return;
			}

			if (op.equals("skip")) return;
			if (op.equals("validate"))
			{
				validate(record, existing);
				return;
			}

			log.trace("data {}: source {}, target {}, operation {}", item, record != null ? record.getId() : "-", existing != null ? existing.getId() : "none", op);
			CoreItem write = existing != null ? existing : CoreItem.of(item);
			if (record != null && record != existing && !options.flag("nocopy") && (source != target || !sourceItem.equals(item))) copy(record, write);
			for (Map.Entry<String, String> pair : options.pairs("D.").entrySet()) assign(write, pair.getKey(), scope.value(pair.getValue()));

			String transform = options.get("transform");
			if (transform != null) scope.with("R", write).scripts().execute(transform, scope.with("R", write).variables());

			if (log.isTraceEnabled())
			{
				List<String> changed = new ArrayList<>();
				for (Attribute attribute : write.getModifiedAttributes()) changed.add(attribute.getName());
				log.trace("data {}: values to write {}", item, changed);
			}
			String done = write(write);
			log.trace("data {} {}: {}", item, write.getId(), done != null ? done : "nothing to write");
			if (done != null && index != null) remember(done, write);
			if (done != null)
			{
				result = result.plus(new ShellResult(0, 1, 0).with("ids", new ArrayList<>(Collections.singletonList(write.getId())))
						.with("last", ShellContext.view(write)));
				report(done + " " + item + " " + write.getId());
				if (progress != null) progress.outcome(done);
			}
		}

		private String write(CoreItem write)
		{
			switch (op)
			{
				case "create":
					if (!write.exists())
					{
						target.create(write);
						return "created";
					}
					if (options.flag("updateifexists")) return update(write);
					return null;
				case "update":
					if (write.exists()) return update(write);
					if (options.flag("createifnotexist"))
					{
						target.create(write);
						return "created";
					}
					return null;
				case "delete":
					if (!write.exists()) return null;
					target.delete(item, write.getId());
					return "deleted";
				default:
					if (write.exists()) return update(write);
					List<String> keys = options.getList("keys");
					if (!keys.isEmpty())
					{
						target.merge(write, keys.toArray(new String[0]));
						return "merged";
					}
					target.create(write);
					return "created";
			}
		}

		/**
		 * Set a value to write; on an existing record an unchanged value is not set, so that it is not sent (and a
		 * record without changes is not written at all).
		 */
		private void assign(CoreItem write, String attribute, Object value)
		{
			if (write.exists() && write.getAttribute(attribute) != null && ActionUtility.text(write.get(attribute)).equals(ActionUtility.text(value))) return;
			write.set(attribute, value);
		}

		private String update(CoreItem write)
		{
			if (write.getModifiedAttributes().isEmpty() && write.getAttachments().stream().noneMatch(a -> a.isNew())) return null;
			target.update(write);
			return "updated";
		}

		private void validate(CoreItem record, CoreItem existing)
		{
			boolean on = existing != null;
			String display = options.get("display", "all");
			if (!display.equals("all") && !display.equals(on ? "on" : "off")) return;

			CoreItem shown = existing != null ? existing : record;
			List<String> select = options.getList("select");
			String line;
			if (select.isEmpty() || shown == null) line = shown != null ? shown.getId() : "-";
			else
			{
				List<String> values = new ArrayList<>();
				for (String attribute : select) values.add(ActionUtility.text(ActionUtility.value(shown, attribute)));
				line = String.join(options.get("separator", ","), values);
			}

			result = result.plus(new ShellResult(0, 1, 0));
			report((on ? "on  " : "off ") + line);
			if (progress != null) progress.outcome(on ? "on" : "off");
		}

		private void report(String line)
		{
			if (options.flag("report") || op != null && op.equals("validate")) context.out().println(line);
			if (dataOut != null) dataOut.println(line);
		}

		private void copy(CoreItem record, CoreItem write)
		{
			if (targetType == null) targetType = target.describe(item);

			for (Attribute attribute : record.getAttributes())
			{
				AttributeDefinition definition = targetType.attribute(attribute.getName());
				if (definition == null || definition.readOnly() || definition.type() == AttributeType.ATTACHMENT || attribute.getValue() == null) continue;
				if (!Objects.equals(write.get(attribute.getName()), attribute.getValue())) write.set(attribute.getName(), attribute.getValue());
			}
		}

		private CoreItem match(CoreItem record, ShellContext scope)
		{
			if (options.flag("match.cache") && options.has("match") && !options.has("match.q")) return cached(record, scope);

			ItemQuery query;
			if (options.has("match.q")) query = ItemQuery.nativeQuery(item, scope.text(options.get("match.q")));
			else
			{
				List<Criteria> criteria = new ArrayList<>();
				for (String attribute : options.getList("match"))
				{
					Object value = record != null ? ActionUtility.value(record, attribute) : scope.value(options.pairs("D.").get(attribute));
					if (value == null) return null;
					criteria.add(Criteria.eq(attribute, value));
				}
				if (criteria.isEmpty()) return null;
				query = ItemQuery.of(item).where(criteria.size() == 1 ? criteria.get(0) : Criteria.and(criteria.toArray(new Criteria[0])));
			}

			List<CoreItem> found = target.search(query.limit(2).withKeys()).items();
			log.trace("data {}: match {} -> {} record(s)", item, options.has("match.q") ? options.get("match.q") : options.get("match"), found.size());
			if (found.size() > 1 && !options.flag("firstmatch"))
			{
				throw new ShellException("More than one " + item + " matches " + (options.has("match.q") ? options.get("match.q") : options.get("match"))
						+ " (use -firstmatch)");
			}

			return found.isEmpty() ? null : found.get(0);
		}

		/**
		 * Find the target record in the index of <code>-match.cache</code>: the target records read once per command
		 * (or per cycle of <code>import -watch</code>), by the values of the <code>-match</code> attributes. The index is
		 * kept up to date with the records this command creates, updates and deletes.
		 */
		private CoreItem cached(CoreItem record, ShellContext scope)
		{
			List<String> attributes = options.getList("match");
			List<String> values = new ArrayList<>();
			for (String attribute : attributes)
			{
				Object value = record != null ? ActionUtility.value(record, attribute) : scope.value(options.pairs("D.").get(attribute));
				if (value == null) return null;
				values.add(ActionUtility.text(value));
			}

			index = index();
			List<CoreItem> found = index.get(String.join("\u0001", values));
			if (found == null || found.isEmpty()) return null;
			if (found.size() > 1 && !options.flag("firstmatch"))
			{
				throw new ShellException("More than one " + item + " matches " + options.get("match") + " (use -firstmatch)");
			}
			return found.get(0);
		}

		/** Keep the index of -match.cache up to date after a write. */
		private void remember(String done, CoreItem write)
		{
			String key = key(write);
			if (key == null) return;

			List<CoreItem> found = index.computeIfAbsent(key, k -> new ArrayList<>());
			found.removeIf(other -> other == write || other.getId() != null && other.getId().equals(write.getId()));
			if (!done.equals("deleted")) found.add(0, write);
			if (found.isEmpty()) index.remove(key);
		}

		@SuppressWarnings("unchecked")
		private Map<String, List<CoreItem>> index()
		{
			String name = CACHE + target.name() + "|" + item + "|" + options.get("match");
			Map<String, List<CoreItem>> cache = (Map<String, List<CoreItem>>) context.shared().get(name);
			if (cache != null) return cache;

			Set<String> select = new LinkedHashSet<>(options.getList("match"));
			select.addAll(options.pairs("D.").keySet());
			select.addAll(options.getList("match.select"));

			Map<String, List<CoreItem>> loaded = new HashMap<>();
			ItemQuery query = ItemQuery.of(item).select(select.toArray(new String[0])).withKeys();
			try (Stream<CoreItem> all = target.stream(query))
			{
				all.forEach(found -> {
					String key = key(found);
					if (key != null) loaded.computeIfAbsent(key, k -> new ArrayList<>()).add(found);
				});
			}
			log.debug("-match.cache: {} {} record(s) of {} read", loaded.size(), item, target.name());

			context.shared().put(name, loaded);
			return loaded;
		}

		/** Key of a record in the index: the texts of its -match attributes; <code>null</code> if one is empty */
		private String key(CoreItem record)
		{
			List<String> values = new ArrayList<>();
			for (String attribute : options.getList("match"))
			{
				Object value = ActionUtility.value(record, attribute);
				if (value == null) return null;
				values.add(ActionUtility.text(value));
			}
			return String.join("\u0001", values);
		}

		/**
		 * Source records: one by id, the ids of a native query (read one by one), or criteria in chunks by
		 * ascending id (so that records changed by the operation do not move the next chunks).
		 */
		private Iterator<CoreItem> records()
		{
			List<String> select = options.getList("select");
			int limit = options.getInt("limit", 0);
			int chunk = options.getInt("chunk", ItemQuery.DEFAULT_LIMIT);

			if (options.has("id"))
			{
				ItemQuery read = ItemQuery.of(sourceItem).withKeys();
				if (!select.isEmpty()) read.select(select.toArray(new String[0]));
				CoreItem found = source.read(read, context.text(options.get("id")));
				log.debug("data {}: source record {} {}", item, context.text(options.get("id")), found != null ? "found" : "not found");
				return found != null ? Collections.singletonList(found).iterator() : Collections.<CoreItem>emptyIterator();
			}

			if (options.has("q"))
			{
				List<String> ids = new ArrayList<>();
				String query = context.text(options.get("q"));
				for (int offset = 0; ; offset += chunk)
				{
					ItemPage<CoreItem> page = source.search(ItemQuery.nativeQuery(sourceItem, query).select().offset(offset).limit(chunk));
					for (CoreItem found : page.items())
					{
						if (limit == 0 || ids.size() < limit) ids.add(found.getId());
					}
					if (!page.hasNext() || limit > 0 && ids.size() >= limit) break;
				}
				log.debug("data {}: {} source record(s) of {} match the native query {}", item, ids.size(), sourceItem, query);

				return new Iterator<CoreItem>()
				{
					private final Iterator<String> next = ids.iterator();

					@Override
					public boolean hasNext()
					{
						return next.hasNext();
					}

					@Override
					public CoreItem next()
					{
						ItemQuery read = ItemQuery.of(sourceItem).withKeys();
						if (!select.isEmpty()) read.select(select.toArray(new String[0]));
						CoreItem found = source.read(read, next.next());
						return found != null ? found : next();
					}
				};
			}

			Criteria criteria = ActionUtility.criteria(options, context);
			return new Iterator<CoreItem>()
			{
				private Iterator<CoreItem> page = Collections.emptyIterator();
				private String last;
				private boolean done;
				private int count;

				@Override
				public boolean hasNext()
				{
					if (limit > 0 && count >= limit) return false;
					if (!page.hasNext() && !done) fetch();
					return page.hasNext();
				}

				private void fetch()
				{
					Criteria where = criteria;
					if (last != null)
					{
						Criteria after = Criteria.gt(SysAttr.ID.attribute(), last);
						where = where != null ? Criteria.and(where, after) : after;
					}

					ItemQuery query = ItemQuery.of(sourceItem).where(where).orderBy(SysAttr.ID.attribute()).limit(chunk).withKeys();
					if (!select.isEmpty()) query.select(select.toArray(new String[0]));

					List<CoreItem> items = source.search(query).items();
					log.debug("data {}: chunk of {} source record(s) of {}{}", item, items.size(), sourceItem, last != null ? " after " + last : "");
					done = items.size() < chunk;
					if (!items.isEmpty()) last = items.get(items.size() - 1).getId();
					page = items.iterator();
				}

				@Override
				public CoreItem next()
				{
					if (!hasNext()) throw new NoSuchElementException();
					count++;
					return page.next();
				}
			};
		}
	}
}
