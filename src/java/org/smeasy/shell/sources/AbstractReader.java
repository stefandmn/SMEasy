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

import java.io.IOException;
import java.util.Collections;
import java.util.List;

/**
 * Template of the data readers: a format only reads raw rows ({@link #readRow()}); this class takes the header
 * (the names of the format, or the first row with {@link SourceOptions#header()}), removes a byte order mark,
 * skips empty rows and the first {@link SourceOptions#skip()} data rows, and stops after {@link SourceOptions#limit()}.
 */
public abstract class AbstractReader implements SourceReader
{
	private final SourceOptions options;
	private List<String> header;
	private boolean started;
	private int read;
	private int skipped;
	private int returned;
	private int row;

	/**
	 * Create the reader.
	 *
	 * @param options file options
	 */
	protected AbstractReader(SourceOptions options)
	{
		this.options = options != null ? options : SourceOptions.DEFAULT;
	}

	/**
	 * Read the next raw row of the file.
	 *
	 * @return cell texts, <code>null</code> at the end of the file
	 * @throws IOException on a read error
	 */
	protected abstract List<String> readRow() throws IOException;

	/**
	 * Get the column names given by the format itself (e.g. XML element names).
	 *
	 * @return names, <code>null</code> if the format has none (then the first row gives them with a header)
	 * @throws IOException on a read error
	 */
	protected List<String> formatHeader() throws IOException
	{
		return null;
	}

	/**
	 * Get the file options.
	 *
	 * @return options
	 */
	protected final SourceOptions options()
	{
		return options;
	}

	private List<String> raw() throws IOException
	{
		List<String> cells = readRow();
		if (cells != null)
		{
			read++;
			if (read == 1 && !cells.isEmpty() && cells.get(0) != null && cells.get(0).startsWith("\uFEFF")) cells.set(0, cells.get(0).substring(1));
		}
		return cells;
	}

	private void start() throws IOException
	{
		if (started) return;
		started = true;

		List<String> names = formatHeader();
		if (names == null && options.header()) names = raw();
		header = names != null ? Collections.unmodifiableList(names) : Collections.<String>emptyList();
	}

	@Override
	public final List<String> header() throws IOException
	{
		start();
		return header;
	}

	@Override
	public final List<String> next() throws IOException
	{
		start();
		if (options.limit() > 0 && returned >= options.limit()) return null;

		for (List<String> cells = raw(); cells != null; cells = raw())
		{
			if (isEmpty(cells)) continue;
			if (skipped < options.skip())
			{
				skipped++;
				continue;
			}

			returned++;
			row = read;
			return cells;
		}
		return null;
	}

	@Override
	public final int row()
	{
		return row;
	}

	private static boolean isEmpty(List<String> cells)
	{
		for (String cell : cells)
		{
			if (cell != null && !cell.isEmpty()) return false;
		}
		return true;
	}
}
