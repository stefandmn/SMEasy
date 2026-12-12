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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Options of a shell command: <code>-key value</code>, flags without value (<code>-force</code>), repeated keys and
 * positional arguments, in any order after the action name.
 * <ul>
 * 	<li>a flag ({@link #FLAGS}, also with a prefix: <code>-call.force</code>) takes no value, so the next token stays
 * 	a positional argument (<code>search -total incident</code>); only <code>true</code> / <code>false</code> right
 * 	after it are its value;</li>
 * 	<li><code>-D attr=value</code> and <code>-Q attr=value</code> (also with a prefix: <code>-call.D attr=value</code>)
 * 	are stored as the keys <code>D.attr</code> / <code>Q.attr</code>, so a job file writes
 * 	<code>D.short_description = text</code>;</li>
 * 	<li>a value is any token that does not start with <code>-</code> followed by a letter (so <code>-5</code> is a
 * 	value); <code>--key</code> is the same as <code>-key</code>;</li>
 * 	<li>options of a nested action carry a prefix (<code>call.op</code>); {@link #nested(String, Set)} builds the
 * 	options of the nested action.</li>
 * </ul>
 */
public final class ShellOptions
{
	private static final Logger log = LoggerFactory.getLogger(ShellOptions.class);

	/** Keys whose values are never shown (logs): a password, a secret, a token */
	private static final Pattern SECRET = Pattern.compile("(?i)(password|passwd|secret|token|apikey|api_key)");

	/** Options without value: the token after them is not taken as their value */
	public static final Set<String> FLAGS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList("attachments", "cache", "createifnotexist",
			"details", "firstmatch", "force", "header", "help", "identifiedonly", "nocopy", "parallel", "progress", "qvalues", "report", "required", "total", "updateifexists")));

	/** Options whose value may start with a minus (a descending sort): the token after them is always their value */
	static final Set<String> VALUED = Collections.unmodifiableSet(new HashSet<>(Arrays.asList("sort")));

	private final Map<String, List<String>> values = new LinkedHashMap<>();
	private final List<String> arguments = new ArrayList<>();

	/**
	 * Parse command line tokens.
	 *
	 * @param tokens tokens
	 * @return options
	 */
	public static ShellOptions parse(String... tokens)
	{
		return parse(Arrays.asList(tokens));
	}

	/**
	 * Parse command line tokens.
	 *
	 * @param tokens tokens
	 * @return options
	 */
	public static ShellOptions parse(List<String> tokens)
	{
		ShellOptions options = new ShellOptions();

		for (int i = 0; i < tokens.size(); i++)
		{
			String token = tokens.get(i);

			if (!isKey(token))
			{
				options.arguments.add(token);
				continue;
			}

			String key = token.startsWith("--") ? token.substring(2) : token.substring(1);
			String value = "true";
			String next = i + 1 < tokens.size() ? tokens.get(i + 1) : null;
			String last = key.substring(key.lastIndexOf('.') + 1);

			// -key=value in one token (not -D attr=value: the pair is the next token)
			int equal = key.indexOf('=');
			if (equal > 0 && !isPairKey(key.substring(0, equal)))
			{
				options.add(key.substring(0, equal), key.substring(equal + 1));
				continue;
			}

			if (FLAGS.contains(last))
			{
				if ("true".equalsIgnoreCase(next) || "false".equalsIgnoreCase(next)) value = tokens.get(++i);
			}
			// a descending sort starts with a minus: -sort -number,state
			else if (next != null && (!isKey(next) || VALUED.contains(last))) value = tokens.get(++i);

			options.add(key, value);
		}

		log.trace("Options of the command line: {}", options);
		return options;
	}

	/**
	 * Read options from properties (a job file): keys without the leading <code>-</code>.
	 *
	 * @param properties properties
	 * @return options
	 */
	public static ShellOptions fromProperties(Properties properties)
	{
		ShellOptions options = new ShellOptions();

		for (String key : properties.stringPropertyNames()) options.add(key, properties.getProperty(key));

		log.trace("Options of the job file: {}", options);
		return options;
	}

	private static boolean isKey(String token)
	{
		if (token == null || token.length() < 2 || token.charAt(0) != '-') return false;
		// an option name has no spaces: "-Submit Date" is a value (a descending sort)
		int end = token.indexOf('=');
		if ((end > 0 ? token.substring(0, end) : token).indexOf(' ') >= 0) return false;

		char next = token.charAt(1) == '-' && token.length() > 2 ? token.charAt(2) : token.charAt(1);

		return Character.isLetter(next);
	}

	private static boolean isPairKey(String key)
	{
		return key.equals("D") || key.equals("Q") || key.endsWith(".D") || key.endsWith(".Q");
	}

	/**
	 * Add a value to a key (a repeated key keeps all its values).
	 *
	 * @param key   key; <code>D</code> / <code>Q</code> keys take an <code>attr=value</code> pair
	 * @param value value
	 * @return these options
	 * @throws ShellException if a <code>D</code> / <code>Q</code> value is not a pair
	 */
	public ShellOptions add(String key, String value)
	{
		if (isPairKey(key))
		{
			int equals = value.indexOf('=');

			if (equals <= 0) throw new ShellException("Option -" + key + " needs attribute=value, not '" + value + "'");

            key = key + "." + value.substring(0, equals).trim();
			value = value.substring(equals + 1);
		}

		values.computeIfAbsent(key, k -> new ArrayList<>()).add(value);
		return this;
	}

	/**
	 * Insert a positional argument.
	 *
	 * @param index position, from 0 to the number of arguments
	 * @param value argument
	 * @return these options
	 */
	public ShellOptions insertArgument(int index, String value)
	{
		arguments.add(index, value);
		return this;
	}

	/**
	 * Set the value of a key, replacing its values.
	 *
	 * @param key   key
	 * @param value value
	 * @return these options
	 */
	public ShellOptions set(String key, String value)
	{
		List<String> list = new ArrayList<>();
		list.add(value);
		values.put(key, list);

		return this;
	}

	/**
	 * Tell whether a key is present.
	 *
	 * @param key key
	 * @return <code>true</code> if present
	 */
	public boolean has(String key)
	{
		return values.containsKey(key);
	}

	/**
	 * Get the (last) value of a key.
	 *
	 * @param key key
	 * @return value, <code>null</code> if absent
	 */
	public String get(String key)
	{
		List<String> list = values.get(key);
		return list != null && !list.isEmpty() ? list.get(list.size() - 1) : null;
	}

	/**
	 * Get the value of a key.
	 *
	 * @param key      key
	 * @param fallback value when absent
	 * @return value
	 */
	public String get(String key, String fallback)
	{
		String value = get(key);

		return value != null ? value : fallback;
	}

	/**
	 * Get a required value.
	 *
	 * @param key key
	 * @return value
	 * @throws ShellException if absent
	 */
	public String required(String key)
	{
		String value = get(key);
		if (value == null || value.trim().isEmpty()) throw new ShellException("Option -" + key + " is required");
		return value;
	}

	/**
	 * Get an integer value.
	 *
	 * @param key      key
	 * @param fallback value when absent
	 * @return value
	 * @throws ShellException if not a number
	 */
	public int getInt(String key, int fallback)
	{
		String value = get(key);
		if (value == null) return fallback;

		try
		{
			return Integer.parseInt(value.trim());
		}
		catch (NumberFormatException e)
		{
			throw new ShellException("Option -" + key + " needs a number, not '" + value + "'");
		}
	}

	/**
	 * Get a flag: present without value, or <code>true</code> / <code>yes</code> / <code>on</code>.
	 *
	 * @param key key
	 * @return flag
	 */
	public boolean flag(String key)
	{
		String value = get(key);
		return value != null && (value.equalsIgnoreCase("true") || value.equalsIgnoreCase("yes") || value.equalsIgnoreCase("on"));
	}

	/**
	 * Get a comma separated list.
	 *
	 * @param key key
	 * @return values, empty if absent
	 */
	public List<String> getList(String key)
	{
		String value = get(key);
		List<String> list = new ArrayList<>();

		if (value == null) return list;

		for (String part : value.split(","))
		{
			if (!part.trim().isEmpty()) list.add(part.trim());
		}

		return list;
	}

	/**
	 * Get the pairs of a prefix, e.g. <code>D.</code>: attribute name to value, in the order given.
	 *
	 * @param prefix prefix including the dot
	 * @return pairs
	 */
	public Map<String, String> pairs(String prefix)
	{
		Map<String, String> pairs = new LinkedHashMap<>();

		for (Map.Entry<String, List<String>> entry : values.entrySet())
		{
			String key = entry.getKey();
			if (key.startsWith(prefix) && key.length() > prefix.length() && !entry.getValue().isEmpty())
			{
				pairs.put(key.substring(prefix.length()), entry.getValue().get(entry.getValue().size() - 1));
			}
		}

		return pairs;
	}

	/**
	 * Get the positional arguments.
	 *
	 * @return arguments
	 */
	public List<String> arguments()
	{
		return Collections.unmodifiableList(arguments);
	}

	/**
	 * Get a positional argument, or an option when the argument is absent.
	 *
	 * @param index position
	 * @param key   option used when the argument is absent
	 * @return value, <code>null</code> if neither is given
	 */
	public String argument(int index, String key)
	{
		return index < arguments.size() ? arguments.get(index) : get(key);
	}

	/**
	 * Get the keys.
	 *
	 * @return keys, in the order given
	 */
	public Set<String> keys()
	{
		return Collections.unmodifiableSet(values.keySet());
	}

	/**
	 * Build the options of a nested action: the options of this action that it does not use itself (<code>own</code>
	 * keys and their pairs), overridden by the options with the prefix (<code>call.op</code> becomes <code>op</code>).
	 *
	 * @param prefix prefix of the nested options, without the dot (e.g. <code>call</code>)
	 * @param own    keys used by this action (not inherited); <code>D</code> / <code>Q</code> stand for their pairs
	 * @return options of the nested action
	 */
	public ShellOptions nested(String prefix, Set<String> own)
	{
		ShellOptions nested = new ShellOptions();
		String dotted = prefix + ".";

		for (Map.Entry<String, List<String>> entry : values.entrySet())
		{
			String key = entry.getKey();
			if (key.startsWith(dotted) || own.contains(key) || own.contains(key.contains(".") ? key.substring(0, key.indexOf('.')) : key)) continue;
			nested.values.put(key, new ArrayList<>(entry.getValue()));
		}
		for (Map.Entry<String, List<String>> entry : values.entrySet())
		{
			String key = entry.getKey();
			if (key.startsWith(dotted)) nested.values.put(key.substring(dotted.length()), new ArrayList<>(entry.getValue()));
		}

		return nested;
	}

	@Override
	public String toString()
	{
		Map<String, Object> shown = new LinkedHashMap<>();
		for (Map.Entry<String, List<String>> entry : values.entrySet())
		{
			shown.put(entry.getKey(), SECRET.matcher(entry.getKey()).find() ? "****" : (entry.getValue().size() == 1 ? entry.getValue().get(0) : entry.getValue()));
		}
		return "ShellOptions" + shown + (arguments.isEmpty() ? "" : " " + arguments);
	}
}
