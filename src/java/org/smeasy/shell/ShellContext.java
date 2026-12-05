package org.smeasy.shell;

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

import java.io.PrintStream;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Execution context of the shell commands: the connectors (by name), the output, the working directory and the
 * variables of the current record (<code>S</code>, <code>T</code>, <code>F</code>, ...). A nested action runs in a
 * child context ({@link #with(String, Object)}) sharing everything but the variables.
 * <p>
 * Values of options are templates ({@link #value(String)}):
 * <ul>
 * 	<li><code>${S.attr}</code>, <code>${T.attr}</code>, <code>${F.attr}</code>: attribute of a record variable (names
 * 	may contain spaces: <code>${S.Short Description}</code>); <code>${S.$id}</code> for the id;</li>
 * 	<li><code>${A}</code>, <code>${1}</code>: column of the current file row, or a variable;</li>
 * 	<li><code>${= expression}</code>: JEXL expression (needs the optional JEXL library);</li>
 * 	<li><code>NULL</code> or an empty text: no value.</li>
 * </ul>
 * A template made of one placeholder only keeps the type of the value (e.g. a date); otherwise the parts are
 * joined as text. An unknown placeholder gives an empty text.
 */
public final class ShellContext
{
	private final Shell shell;
	/** Name of the default connector */
	public static final String DEFAULT_CONNECTOR = "default";

	/**
	 * System property, and key of {@link #shared()}, giving the folder of the job files (<code>run &lt;name&gt;</code>);
	 * the system property wins, so that the command line and Karaf may share one folder
	 */
	public static final String JOBS = "smeasy.jobs";

	private final Function<String, Connector> connectors;
	private final Supplier<Collection<String>> names;
	private final Function<String, Map<String, String>> sources;
	private final Supplier<Collection<String>> sourceNames;
	private final PrintStream out;
	private final Path directory;
	private final Map<String, Object> variables;
	private final ShellContext root;
	private final Map<String, Object> shared;
	private ShellScripts scripts;

	/**
	 * Create a context.
	 *
	 * @param shell      shell running the actions
	 * @param connectors gives a connector by name, <code>null</code> if unknown
	 * @param names      gives the names of the known connectors
	 * @param out        output
	 * @param directory  directory of relative file names
	 */
	public ShellContext(Shell shell, Function<String, Connector> connectors, Supplier<Collection<String>> names, PrintStream out, Path directory)
	{
		this(shell, connectors, names, null, null, out, directory);
	}

	/**
	 * Create a context with data sources (e.g. <code>type = jdbc</code>), read by <code>import -source</code>.
	 *
	 * @param shell       shell running the actions
	 * @param connectors  gives a connector by name, <code>null</code> if unknown
	 * @param names       gives the names of the known connectors
	 * @param sources     gives the definition of a source by name (resolved values, with <code>name</code> and
	 *                    <code>type</code>), <code>null</code> if unknown; <code>null</code> for no sources
	 * @param sourceNames gives the names of the known sources; <code>null</code> for no sources
	 * @param out         output
	 * @param directory   directory of relative file names
	 */
	public ShellContext(Shell shell, Function<String, Connector> connectors, Supplier<Collection<String>> names, Function<String, Map<String, String>> sources,
			Supplier<Collection<String>> sourceNames, PrintStream out, Path directory)
	{
		this(shell, connectors, names, sources, sourceNames, out, directory, new LinkedHashMap<String, Object>(), null);
	}

	private ShellContext(Shell shell, Function<String, Connector> connectors, Supplier<Collection<String>> names, Function<String, Map<String, String>> sources,
			Supplier<Collection<String>> sourceNames, PrintStream out, Path directory, Map<String, Object> variables, ShellContext root)
	{
		this(shell, connectors, names, sources, sourceNames, out, directory, variables, root, root != null ? root.shared : new ConcurrentHashMap<String, Object>());
	}

	private ShellContext(Shell shell, Function<String, Connector> connectors, Supplier<Collection<String>> names, Function<String, Map<String, String>> sources,
			Supplier<Collection<String>> sourceNames, PrintStream out, Path directory, Map<String, Object> variables, ShellContext root, Map<String, Object> shared)
	{
		this.shell = shell;
		this.connectors = connectors;
		this.names = names;
		this.sources = sources;
		this.sourceNames = sourceNames;
		this.out = out;
		this.directory = directory;
		this.variables = variables;
		this.root = root;
		this.shared = shared;
	}

	/**
	 * Get a child context with one more variable.
	 *
	 * @param name  variable name
	 * @param value value
	 * @return child context
	 */
	public ShellContext with(String name, Object value)
	{
		Map<String, Object> child = new LinkedHashMap<>(variables);
		child.put(name, value);
		return new ShellContext(shell, connectors, names, sources, sourceNames, out, directory, child, root != null ? root : this);
	}

	/**
	 * Get the same context writing to another console, e.g. one that prefixes the lines of a job: same variables,
	 * same shared values, nested only when this one is.
	 *
	 * @param console console
	 * @return context
	 */
	public ShellContext withOut(PrintStream console)
	{
		return new ShellContext(shell, connectors, names, sources, sourceNames, console, directory, new LinkedHashMap<>(variables), root, shared);
	}

	/**
	 * Get a child context with a record variable (<code>S</code>, <code>T</code>): the {@link #view(CoreItem)} of
	 * the item.
	 *
	 * @param name variable name
	 * @param item item, <code>null</code> for none
	 * @return child context
	 */
	public ShellContext withRecord(String name, CoreItem item)
	{
		return with(name, view(item));
	}

	/**
	 * Tell whether this context belongs to a nested action (it has a parent context).
	 *
	 * @return <code>true</code> for a nested action
	 */
	public boolean isNested()
	{
		return root != null;
	}

	/**
	 * Get the shell running the actions (to run nested actions).
	 *
	 * @return shell
	 */
	public Shell shell()
	{
		return shell;
	}

	/**
	 * Get a connector.
	 *
	 * @param name connector name
	 * @return connector
	 * @throws ShellException if there is no such connector
	 */
	public Connector connector(String name)
	{
		if (name == null) throw new ShellException("No connector given (option -config)");

        Connector connector = connectors.apply(name);

        if (connector == null) throw new ShellException("Unknown connector '" + name + "'; known: " + connectorNames());

        return connector;
	}

	/**
	 * Get the default connector: the connector named <code>default</code> (e.g. from
	 * <code>conf/default.properties</code>), else the only known connector.
	 *
	 * @return connector name, <code>null</code> if there is none or several connectors without a default
	 */
	public String defaultConnector()
	{
		Collection<String> known = connectorNames();

		if (known.contains(DEFAULT_CONNECTOR)) return DEFAULT_CONNECTOR;
		return known.size() == 1 ? known.iterator().next() : null;
	}

	/**
	 * Get the names of the known connectors.
	 *
	 * @return names
	 */
	public Collection<String> connectorNames()
	{
		return names.get();
	}

	/**
	 * Get the values shared by all the actions of one command (the root context and its children), e.g. the cache
	 * of <code>data -match.cache</code>; they live as long as the command.
	 *
	 * @return shared values (thread-safe map)
	 */
	public Map<String, Object> shared()
	{
		return shared;
	}

	/**
	 * Get the folder of the job files: the system property {@value #JOBS}, else the folder set by the runtime
	 * (command line: <code>conf/jobs</code>, Karaf: <code>etc/jobs</code>), else <code>jobs</code> of the working directory.
	 *
	 * @return folder of the job files (it may not exist)
	 */
	public Path jobs()
	{
		String property = System.getProperty(JOBS);
		if (property != null && !property.trim().isEmpty()) return file(property.trim());

		Object folder = shared.get(JOBS);
		return folder != null ? (Path) folder : directory.resolve("jobs");
	}

	/**
	 * Get the definition of a data source (<code>import -source</code>).
	 *
	 * @param name source name
	 * @return definition: resolved values, with <code>name</code> and <code>type</code>
	 * @throws ShellException if there is no such source
	 */
	public Map<String, String> source(String name)
	{
		if (name == null) throw new ShellException("No source given (option -source)");

		Map<String, String> definition = sources != null ? sources.apply(name) : null;
		if (definition == null) throw new ShellException("Unknown source '" + name + "'; known: " + sourceNames());

		return definition;
	}

	/**
	 * Get the names of the known data sources.
	 *
	 * @return names, empty if there are none
	 */
	public Collection<String> sourceNames()
	{
		return sourceNames != null ? sourceNames.get() : Collections.<String>emptyList();
	}

	/**
	 * Get the output.
	 *
	 * @return output
	 */
	public PrintStream out()
	{
		return out;
	}

	/**
	 * Resolve a file name against the working directory.
	 *
	 * @param file file name
	 * @return path
	 */
	public Path file(String file)
	{
		if (file.startsWith("~/")) file = System.getProperty("user.home") + file.substring(1);

        return directory.resolve(file);
	}

	/**
	 * Get the variables.
	 *
	 * @return variables
	 */
	public Map<String, Object> variables()
	{
		return Collections.unmodifiableMap(variables);
	}

	/**
	 * Tell whether the command was interrupted (Ctrl-C in Karaf).
	 *
	 * @return <code>true</code> if interrupted
	 */
	public boolean interrupted()
	{
		return Thread.currentThread().isInterrupted();
	}

	/**
	 * Get the script engine (JEXL), created on first use.
	 *
	 * @return script engine
	 * @throws ShellException if JEXL is not on the class path
	 */
	public ShellScripts scripts()
	{
		ShellContext owner = root != null ? root : this;

		if (owner.scripts == null)
		{
			try
			{
				owner.scripts = new ShellScripts(owner);
			}
			catch (NoClassDefFoundError e)
			{
				throw new ShellException("Expressions need Apache JEXL on the class path (libs/optional/commons-jexl3-*.jar)", e);
			}
		}

		return owner.scripts;
	}

	/**
	 * Evaluate a condition (JEXL) with the variables of this context.
	 *
	 * @param condition condition, <code>null</code> for none
	 * @return <code>true</code> if there is no condition or it holds
	 */
	public boolean test(String condition)
	{
		if (condition == null || condition.trim().isEmpty()) return true;

		return Boolean.TRUE.equals(scripts().evaluate(condition, variables));
	}

	/**
	 * Resolve a template (see the class description).
	 *
	 * @param template template, may be <code>null</code>
	 * @return value, <code>null</code> for no value
	 */
	public Object value(String template)
	{
		if (template == null || template.isEmpty() || template.equals("NULL")) return null;

		int start = template.indexOf("${");
		if (start < 0) return template;

		int end = end(template, start);
		if (start == 0 && end == template.length() - 1) return placeholder(template.substring(2, end));

		StringBuilder text = new StringBuilder();
		int position = 0;

		while (start >= 0 && end > start)
		{
			text.append(template, position, start);
			Object value = placeholder(template.substring(start + 2, end));
			if (value != null) text.append(value);

			position = end + 1;
			start = template.indexOf("${", position);
			end = start >= 0 ? end(template, start) : -1;
		}

		text.append(template.substring(position));

		return text.length() == 0 ? null : text.toString();
	}

	/**
	 * Resolve a template as text.
	 *
	 * @param template template
	 * @return text, <code>null</code> for no value
	 */
	public String text(String template)
	{
		Object value = value(template);
		return value != null ? String.valueOf(value) : null;
	}

	private static int end(String template, int start)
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

	private Object placeholder(String name)
	{
		String key = name.trim();
		if (key.startsWith("=")) return scripts().evaluate(key.substring(1), variables);

		if (variables.containsKey(key)) return variables.get(key);

		int dot = key.indexOf('.');
		if (dot > 0 && variables.containsKey(key.substring(0, dot))) return navigate(variables.get(key.substring(0, dot)), key.substring(dot + 1));

		Object row = variables.get("F");
		if (row instanceof Map && ((Map<?, ?>) row).containsKey(key)) return ((Map<?, ?>) row).get(key);

		return null;
	}

	/**
	 * Follow a dotted path in maps and lists: a map key may itself contain dots (<code>assigned_to.value</code>,
	 * <code>Short Description</code>), a list is indexed by number (<code>items.0.number</code>).
	 *
	 * @param value start value
	 * @param path  dotted path
	 * @return value at the path, <code>null</code> if there is none
	 */
	static Object navigate(Object value, String path)
	{
		if (value instanceof Map)
		{
			Map<?, ?> map = (Map<?, ?>) value;
			if (map.containsKey(path)) return map.get(path);

			for (int dot = path.indexOf('.'); dot > 0; dot = path.indexOf('.', dot + 1))
			{
				if (map.containsKey(path.substring(0, dot))) return navigate(map.get(path.substring(0, dot)), path.substring(dot + 1));
			}
			return null;
		}

		if (value instanceof List)
		{
			List<?> list = (List<?>) value;
			int dot = path.indexOf('.');
			String head = dot > 0 ? path.substring(0, dot) : path;
			if (head.isEmpty() || !head.chars().allMatch(Character::isDigit)) return null;

			int index = Integer.parseInt(head);
			if (index >= list.size()) return null;
			return dot > 0 ? navigate(list.get(index), path.substring(dot + 1)) : list.get(index);
		}

		return null;
	}

	/**
	 * Get the variable view of an item: attribute values by name plus <code>$id</code>, <code>$createdOn</code>,
	 * <code>$createdBy</code>, <code>$modifiedOn</code>, <code>$modifiedBy</code>, <code>$display</code> (display key),
	 * <code>$linked</code> (linked keys by name), the values also by field id (when the definitions have one) and
	 * <code>id</code> (when no attribute has that name).
	 *
	 * @param item item, may be <code>null</code>
	 * @return view, <code>null</code> for <code>null</code>
	 */
	public static Map<String, Object> view(CoreItem item)
	{
		if (item == null) return null;

		Map<String, Object> view = new HashMap<>();
		for (Attribute attribute : item.getAttributes()) view.put(attribute.getName(), attribute.getValue());
		for (Attribute attribute : item.getAttributes())
		{
			// also by field id (AR System: ${S.179}), when no attribute has that name
			String id = attribute.getDefinition() != null ? attribute.getDefinition().id() : null;
			if (id != null && !id.equals(attribute.getName())) view.putIfAbsent(id, attribute.getValue());
		}
		view.put("$id", item.getId());
		view.put("$createdOn", item.getCreatedOn());
		view.put("$createdBy", item.getCreatedBy());
		view.put("$modifiedOn", item.getModifiedOn());
		view.put("$modifiedBy", item.getModifiedBy());
		view.put("$display", item.getDisplayKey());
		view.put("$linked", item.getLinkedKeys());
		view.putIfAbsent("id", item.getId());
		return view;
	}
}
