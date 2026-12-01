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
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Where the rows of an <code>import</code> come from: a file, a URL or an API of a connector
 * ({@link Sources#resolve}). A source is opened once by a reader.
 */
public interface Source
{
	/**
	 * Get the name of the source: file name or URL path, used for the type (extension) and in messages.
	 *
	 * @return name
	 */
	String name();

	/**
	 * Get the content type announced by the source.
	 *
	 * @return content type, <code>null</code> if unknown (files)
	 */
	default String contentType()
	{
		return null;
	}

	/**
	 * Open the content.
	 *
	 * @return stream, closed by the reader
	 * @throws IOException if the content cannot be read
	 */
	InputStream open() throws IOException;

	/**
	 * Get the source of a local file.
	 *
	 * @param file file
	 * @return source
	 */
	static Source file(Path file)
	{
		return new Source()
		{
			@Override
			public String name()
			{
				return file.toString();
			}

			@Override
			public InputStream open() throws IOException
			{
				return Files.newInputStream(file);
			}
		};
	}
}
