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
import java.util.List;

/**
 * Rows read from a data file, as cell texts. Implementations usually extend {@link AbstractReader}.
 */
public interface SourceReader extends AutoCloseable
{
	/**
	 * Get the column names: the names given by the format (e.g. XML element names) or the first row when the
	 * file has a header.
	 *
	 * @return names, empty if there are none
	 * @throws IOException on a read error
	 */
	List<String> header() throws IOException;

	/**
	 * Read the next data row.
	 *
	 * @return cell texts, <code>null</code> at the end
	 * @throws IOException on a read error
	 */
	List<String> next() throws IOException;

	/**
	 * Get the position of the last row returned by {@link #next()} among the rows of the file (1-based, header and
	 * skipped rows included), for messages.
	 *
	 * @return row number, 0 before the first row
	 */
	int row();

	/**
	 * Confirm that every row returned so far has been processed: a reader with a position (e.g. the state of a
	 * {@link JdbcReader}) saves it, so that the next run starts after these rows. Called by <code>import</code> after
	 * each batch and at the end; files have no position (nothing to do).
	 *
	 * @throws IOException if the position cannot be saved
	 */
	default void commit() throws IOException
	{
		// files have no position
	}

	@Override
	void close() throws IOException;
}
