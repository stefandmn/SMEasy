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

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Periodic report of a long action (<code>-progress</code>, as the loop indicator of
 * <a href="https://github.com/stefandmn/AREasy">AREasy</a>): every <code>n</code> records a line on the console and
 * in the log (INFO) with the records read and processed, the outcomes (created, updated, ...), the errors, the time
 * and the rate. Off unless <code>-progress</code> is given; <code>-progress.every &lt;n&gt;</code> sets the interval.
 * <pre>
 * data HPD:Help Desk: 1000 read, 995 processed (640 created, 355 updated), 5 error(s), 3m12s, 312/min
 * </pre>
 */
public final class ShellProgress
{
	private static final Logger log = LoggerFactory.getLogger(ShellProgress.class);

	/** Option switching the report on */
	public static final String OPTION = "progress";

	private final ShellContext context;
	private final String label;
	private final long every;
	private final long start = System.currentTimeMillis();
	private final Map<String, Long> outcomes = new LinkedHashMap<>();
	private long reported;

	private ShellProgress(ShellContext context, String label, long every)
	{
		this.context = context;
		this.label = label;
		this.every = every;
	}

	/**
	 * Create the report of an action, or none when <code>-progress</code> is not given.
	 *
	 * @param options  options of the action
	 * @param context  context (console)
	 * @param label    name of the report, e.g. <code>data HPD:Help Desk</code>
	 * @param fallback interval when <code>-progress.every</code> is not given
	 * @return report, <code>null</code> when it is off
	 */
	public static ShellProgress of(ShellOptions options, ShellContext context, String label, int fallback)
	{
		if (!options.flag(OPTION)) return null;

		int every = options.getInt(OPTION + ".every", fallback);
		return new ShellProgress(context, label, Math.max(every, 1));
	}

	/**
	 * Count an outcome of a record (created, updated, deleted, written, ...).
	 *
	 * @param outcome outcome, <code>null</code> for none
	 */
	public void outcome(String outcome)
	{
		if (outcome != null) outcomes.merge(outcome, 1L, Long::sum);
	}

	/**
	 * Report when the records read crossed the next interval.
	 *
	 * @param result counters so far
	 */
	public void update(ShellResult result)
	{
		if (result.records() / every > reported / every) print(result);
	}

	/**
	 * Report a step that is done, e.g. a step of a flow.
	 *
	 * @param text what was done
	 */
	public void step(String text)
	{
		String line = label + ": " + text + ", " + elapsed(System.currentTimeMillis() - start);
		context.out().println(line);
		log.info(line);
	}

	private void print(ShellResult result)
	{
		reported = result.records();
		long millis = System.currentTimeMillis() - start;

		StringBuilder line = new StringBuilder(label).append(": ").append(result.records()).append(" read, ").append(result.processed()).append(" processed");

        if (!outcomes.isEmpty())
		{
			line.append(" (");
			boolean first = true;
			for (Map.Entry<String, Long> outcome : outcomes.entrySet())
			{
				line.append(first ? "" : ", ").append(outcome.getValue()).append(' ').append(outcome.getKey());
				first = false;
			}
			line.append(')');
		}

		line.append(", ").append(result.errors()).append(" error(s), ").append(elapsed(millis));
		if (millis > 0) line.append(", ").append(result.records() * 60000 / millis).append("/min");

		context.out().println(line);
		log.info(line.toString());
	}

	private static String elapsed(long millis)
	{
		long seconds = millis / 1000;
		if (seconds < 60) return seconds + "s";
		if (seconds < 3600) return (seconds / 60) + "m" + String.format("%02d", seconds % 60) + "s";

        return (seconds / 3600) + "h" + String.format("%02d", seconds / 60 % 60) + "m";
	}
}
