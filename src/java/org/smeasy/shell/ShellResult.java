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

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Result of an executed command: counters, added up from nested commands, and named outputs that a
 * <code>flow</code> gives to its next steps (e.g. <code>count</code>, <code>first</code>, <code>last</code>,
 * <code>ids</code>).
 *
 * @param records   records read (source records, file rows)
 * @param processed records written or reported
 * @param errors    records that failed (with <code>-force</code>)
 * @param outputs   named outputs of the command
 */
public record ShellResult(long records, long processed, long errors, Map<String, Object> outputs)
{
	/** Nothing counted, no outputs. */
	public static final ShellResult NONE = new ShellResult(0, 0, 0);

	/**
	 * Validates the components and copies the outputs.
	 *
	 * @param records   records read
	 * @param processed records written or reported
	 * @param errors    records that failed
	 * @param outputs   named outputs, <code>null</code> for none
	 */
	public ShellResult
	{
		outputs = outputs != null ? Collections.unmodifiableMap(new LinkedHashMap<>(outputs)) : Collections.<String, Object>emptyMap();
	}

	/**
	 * Create a result without outputs.
	 *
	 * @param records   records read
	 * @param processed records written or reported
	 * @param errors    records that failed
	 */
	public ShellResult(long records, long processed, long errors)
	{
		this(records, processed, errors, null);
	}

	/**
	 * Get a result with one more output.
	 *
	 * @param name  output name
	 * @param value value
	 * @return new result
	 */
	public ShellResult with(String name, Object value)
	{
		Map<String, Object> copy = new LinkedHashMap<>(outputs);
		copy.put(name, value);
		return new ShellResult(records, processed, errors, copy);
	}

	/**
	 * Add two results: counters are summed; outputs of the other result win, except lists, which are joined.
	 *
	 * @param other other result
	 * @return sum
	 */
	public ShellResult plus(ShellResult other)
	{
		Map<String, Object> merged = new LinkedHashMap<>(outputs);
		for (Map.Entry<String, Object> output : other.outputs.entrySet())
		{
			Object mine = merged.get(output.getKey());
			if (mine instanceof List && output.getValue() instanceof List)
			{
				List<Object> joined = new ArrayList<>((List<?>) mine);
				joined.addAll((List<?>) output.getValue());
				merged.put(output.getKey(), joined);
			}
			else merged.put(output.getKey(), output.getValue());
		}

		return new ShellResult(records + other.records, processed + other.processed, errors + other.errors, merged);
	}

	/**
	 * Describe the result for the logs: the counters and the outputs in short (a list by its size, a map by its keys,
	 * a long text cut).
	 *
	 * @return description
	 */
	@Override
	public String toString()
	{
		Map<String, Object> shown = new LinkedHashMap<>();
		for (Map.Entry<String, Object> output : outputs.entrySet())
		{
			Object value = output.getValue();
			if (value instanceof List) shown.put(output.getKey(), ((List<?>) value).size() + " item(s)");
			else if (value instanceof Map) shown.put(output.getKey(), "{" + String.join(", ", keys((Map<?, ?>) value)) + "}");
			else if (value != null && String.valueOf(value).length() > 80) shown.put(output.getKey(), String.valueOf(value).substring(0, 80) + "...");
			else shown.put(output.getKey(), value);
		}
		return "ShellResult[records=" + records + ", processed=" + processed + ", errors=" + errors + (shown.isEmpty() ? "" : ", outputs=" + shown) + "]";
	}

	private static List<String> keys(Map<?, ?> map)
	{
		List<String> keys = new ArrayList<>();
		for (Object key : map.keySet())
		{
			if (keys.size() == 10)
			{
				keys.add("...");
				break;
			}
			keys.add(String.valueOf(key));
		}
		return keys;
	}
}
