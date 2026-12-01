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

import org.smeasy.shell.ShellException;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * A data format of the <code>import</code> and <code>export</code> actions, read from a {@link Source} (file, URL,
 * connector API) and written to a file. The built-in formats are csv / tsv / txt, xml, json and xls / xlsx; more
 * formats are added with {@link Sources#register(SourceFormat)} or, on a plain class path, as
 * {@link java.util.ServiceLoader} providers of this interface.
 */
public interface SourceFormat
{
	/**
	 * Get the types handled: file extensions in lower case, e.g. <code>csv</code>, <code>txt</code>.
	 *
	 * @return types
	 */
	List<String> types();

	/**
	 * Open a source for reading.
	 *
	 * @param source  source (file, URL, connector API)
	 * @param type    type of the source (one of {@link #types()})
	 * @param options source options
	 * @return reader
	 * @throws IOException     if the source cannot be opened
	 * @throws ShellException if the format cannot be read
	 */
	SourceReader reader(Source source, String type, SourceOptions options) throws IOException;

	/**
	 * Create a file.
	 *
	 * @param file    file
	 * @param type    type of the file (one of {@link #types()})
	 * @param header  column names
	 * @param options options (separator)
	 * @return writer
	 * @throws IOException     if the file cannot be created
	 * @throws ShellException if the format cannot be written
	 */
	default SourceWriter writer(Path file, String type, List<String> header, SourceOptions options) throws IOException
	{
		throw new ShellException("Files of type '" + type + "' cannot be written");
	}
}
