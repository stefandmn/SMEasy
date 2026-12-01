package org.smeasy.shell.sources;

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

import org.smeasy.shell.ShellOptions;

/**
 * Options of a source or of an export file.
 *
 * @param type      format type (<code>csv</code>, <code>json</code>, ...), <code>null</code> to use the extension or the
 *                  content type
 * @param header    <code>true</code> if the first row holds the column names (formats without names of their own)
 * @param separator separator of delimited text, <code>null</code> for the default of the format
 * @param charset   charset of text formats, <code>null</code> for UTF-8
 * @param sheet     sheet name or 1-based number of a workbook, <code>null</code> for the first
 * @param path      path of the record array in a JSON document (dotted, e.g. <code>data.items</code>),
 *                  <code>null</code> to find it
 * @param skip      number of data rows to skip
 * @param limit     maximum number of data rows, 0 for all
 */
public record SourceOptions(String type, boolean header, String separator, String charset, String sheet, String path, int skip, int limit)
{
	/** No options: type from the name, no header, defaults of the format. */
	public static final SourceOptions DEFAULT = new SourceOptions(null, false, null, null, null, null, 0, 0);

	/**
	 * Read the source options of a shell command: <code>-type</code>, <code>-header</code>, <code>-separator</code>,
	 * <code>-charset</code>, <code>-sheet</code>, <code>-path</code>, <code>-skip</code>, <code>-limit</code>.
	 *
	 * @param options command options
	 * @return source options
	 */
	public static SourceOptions from(ShellOptions options)
	{
		return new SourceOptions(options.get("type"), options.flag("header"), options.get("separator"), options.get("charset"), options.get("sheet"),
				options.get("path"), options.getInt("skip", 0), options.getInt("limit", 0));
	}

	/**
	 * Get the separator character.
	 *
	 * @param fallback separator of the format
	 * @return separator (<code>\t</code> or <code>tab</code> give a tab)
	 */
	public char separator(char fallback)
	{
		if (separator == null || separator.isEmpty()) return fallback;
		return separator.equals("\\t") || separator.equalsIgnoreCase("tab") ? '\t' : separator.charAt(0);
	}
}
