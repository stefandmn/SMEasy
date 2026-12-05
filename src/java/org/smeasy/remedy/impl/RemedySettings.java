package org.smeasy.remedy.impl;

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

import org.smeasy.core.api.config.ConnectorConfig;

import java.util.Map;

/**
 * Settings of the <code>remedy</code> adapter, read from {@link ConnectorConfig#extra()}:
 * <ul>
 * 	<li><code>auth.string</code>: AR authentication string (e.g. a Windows domain), optional;</li>
 * 	<li><code>locale</code>, <code>timezone</code>: locale and time zone of the AR session, optional;</li>
 * 	<li><code>merge.type</code>: what a merge does with the entry matching the keys, as in
 * 	<a href="https://github.com/stefandmn/AREasy">AREasy</a>: <code>dupmerge</code> (default: the values given are
 * 	written, the others kept), <code>dupoverwrite</code> (the entry is replaced), <code>duperror</code> (error),
 * 	<code>dupnewid</code> (a new entry), or the AR number;</li>
 * 	<li><code>merge.options</code>: <code>norequired</code> (no check of the required fields), <code>nopattern</code>
 * 	(no check of the field patterns), <code>noworkflow</code> (no filters fired), comma separated;</li>
 * 	<li><code>merge.multimatch</code>: several entries matching the merge keys, <code>nothing</code> (default: none is
 * 	changed), <code>first</code> (the first one is changed) or <code>all</code>;</li>
 * 	<li><code>sessions</code>: AR sessions of the connector, used by concurrent calls (default 1: the calls are
 * 	serialized), e.g. the parallel jobs of <code>run -parallel</code>.</li>
 * </ul>
 * Keys of the items: see {@link org.smeasy.core.api.config.KeyConfig}.
 *
 * @param authString  authentication string, <code>null</code> for none
 * @param locale      locale, <code>null</code> for the server default
 * @param timeZone    time zone, <code>null</code> for the server default
 * @param mergeType   merge type and options of <code>mergeEntry</code> (<code>Constants.AR_MERGE_*</code>)
 * @param multimatch  multi-match option of <code>mergeEntry</code> (<code>Constants.AR_MERGE_MULTIOPTIONS_*</code>)
 * @param sessions    AR sessions of the connector (at least 1)
 */
public record RemedySettings(String authString, String locale, String timeZone, int mergeType, int multimatch, int sessions)
{
	/** <code>AR_MERGE_ENTRY_DUP_ERROR</code> .. <code>AR_MERGE_ENTRY_DUP_MERGE</code> (values of the AR API) */
	private static final int DUP_ERROR = 1, DUP_NEW_ID = 2, DUP_OVERWRITE = 3, DUP_MERGE = 4;

	/** <code>AR_MERGE_NO_REQUIRED_INCREMENT</code>, <code>AR_MERGE_NO_PATTERNS_INCREMENT</code>, <code>AR_MERGE_NO_WORKFLOW_FIRED</code> */
	private static final int NO_REQUIRED = 1024, NO_PATTERNS = 2048, NO_WORKFLOW = 4096;

	/**
	 * Read the settings of a connector configuration.
	 *
	 * @param config connector configuration
	 * @return settings
	 */
	public static RemedySettings from(ConnectorConfig config)
	{
		Map<String, String> extra = config.extra();
		return new RemedySettings(extra.get("auth.string"), extra.get("locale"), extra.get("timezone"),
				mergeType(extra.get("merge.type"), extra.get("merge.options")), multimatch(extra.get("merge.multimatch")), sessions(extra.get("sessions")));
	}

	private static int sessions(String sessions)
	{
		if (sessions == null || sessions.trim().isEmpty()) return 1;
		try
		{
			return Math.max(1, Integer.parseInt(sessions.trim()));
		}
		catch (NumberFormatException e)
		{
			throw new IllegalArgumentException("sessions must be a number: " + sessions, e);
		}
	}

	/**
	 * Get the multi-match option of <code>mergeEntry</code>: what to do when several entries match the merge keys.
	 *
	 * @param multimatch nothing (default), first, all, or the AR number
	 * @return <code>AR_MERGE_MULTIOPTIONS_DO_NOTHING</code> (0), <code>_CHANGE_FIRST</code> (1) or <code>_CHANGE_ALL</code> (2)
	 * @throws IllegalArgumentException for an unknown value
	 */
	public static int multimatch(String multimatch)
	{
		String name = multimatch == null || multimatch.trim().isEmpty() ? "nothing" : multimatch.trim().toLowerCase(java.util.Locale.ROOT);
		switch (name)
		{
			case "nothing":
			case "0":
				return 0;
			case "first":
			case "1":
				return 1;
			case "all":
			case "2":
				return 2;
			default:
				throw new IllegalArgumentException("Unknown merge.multimatch '" + multimatch + "' (nothing, first, all)");
		}
	}

	/**
	 * Get the merge type and options of <code>mergeEntry</code>.
	 *
	 * @param type    merge type: dupmerge (default), dupoverwrite, duperror, dupnewid, or a number
	 * @param options options: norequired, nopattern, noworkflow (comma separated)
	 * @return merge type with the options added
	 * @throws IllegalArgumentException for an unknown type or option
	 */
	public static int mergeType(String type, String options)
	{
		String name = type == null || type.trim().isEmpty() ? "dupmerge" : type.trim().toLowerCase(java.util.Locale.ROOT);
		int value;
		switch (name)
		{
			case "dupmerge":
			case "dupupdate":
				value = DUP_MERGE;
				break;
			case "dupoverwrite":
				value = DUP_OVERWRITE;
				break;
			case "duperror":
				value = DUP_ERROR;
				break;
			case "dupnewid":
				value = DUP_NEW_ID;
				break;
			default:
				try
				{
					value = Integer.parseInt(name);
				}
				catch (NumberFormatException e)
				{
					throw new IllegalArgumentException("Unknown merge.type '" + type + "' (dupmerge, dupoverwrite, duperror, dupnewid)");
				}
		}

		if (options == null) return value;
		for (String option : options.split(","))
		{
			String flag = option.trim().toLowerCase(java.util.Locale.ROOT);
			if (flag.isEmpty()) continue;
			if (flag.equals("norequired")) value |= NO_REQUIRED;
			else if (flag.equals("nopattern") || flag.equals("nopatterns")) value |= NO_PATTERNS;
			else if (flag.equals("noworkflow")) value |= NO_WORKFLOW;
			else throw new IllegalArgumentException("Unknown merge.options value '" + option.trim() + "' (norequired, nopattern, noworkflow)");
		}
		return value;
	}
}
