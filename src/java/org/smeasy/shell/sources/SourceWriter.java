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
 * Rows written to a data file; the header is written when the writer is created.
 */
public interface SourceWriter extends AutoCloseable
{
	/**
	 * Write a row: the values of the header columns, in order.
	 *
	 * @param row values (text, numbers, booleans, <code>null</code>)
	 * @throws IOException on a write error
	 */
	void write(List<Object> row) throws IOException;

	@Override
	void close() throws IOException;
}
