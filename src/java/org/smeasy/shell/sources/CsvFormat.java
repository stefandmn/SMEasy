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

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Delimited text (RFC 4180): types <code>csv</code> and <code>txt</code> (separator <code>,</code>) and
 * <code>tsv</code> (tab), unless a separator is given; quoted fields may hold separators, line breaks and doubled
 * quotes. Read and write.
 */
final class CsvFormat implements SourceFormat
{
	@Override
	public List<String> types()
	{
		return Arrays.asList("csv", "txt", "tsv");
	}

	private static char separator(String type, SourceOptions options)
	{
		return options.separator(type.equals("tsv") ? '\t' : ',');
	}

	@Override
	public SourceReader reader(Source source, String type, SourceOptions options) throws IOException
	{
		Charset charset = options.charset() != null ? Charset.forName(options.charset()) : StandardCharsets.UTF_8;
		return new Reader(new BufferedReader(new InputStreamReader(source.open(), charset)), separator(type, options), options);
	}

	@Override
	public SourceWriter writer(Path file, String type, List<String> header, SourceOptions options) throws IOException
	{
		return new Writer(file, separator(type, options), header);
	}

	private static final class Reader extends AbstractReader
	{
		private final BufferedReader in;
		private final char separator;

		Reader(BufferedReader in, char separator, SourceOptions options)
		{
			super(options);
			this.in = in;
			this.separator = separator;
		}

		@Override
		protected List<String> readRow() throws IOException
		{
			int c = in.read();
			if (c < 0) return null;

			List<String> row = new ArrayList<>();
			StringBuilder cell = new StringBuilder();
			boolean quoted = false;

			while (c >= 0)
			{
				if (quoted)
				{
					if (c == '"')
					{
						in.mark(1);
						int next = in.read();
						if (next == '"') cell.append('"');
						else
						{
							quoted = false;
							if (next >= 0) in.reset();
						}
					}
					else cell.append((char) c);
				}
				else if (c == '"' && cell.length() == 0) quoted = true;
				else if (c == separator)
				{
					row.add(cell.toString());
					cell.setLength(0);
				}
				else if (c == '\n' || c == '\r')
				{
					if (c == '\r')
					{
						in.mark(1);
						if (in.read() != '\n') in.reset();
					}
					break;
				}
				else cell.append((char) c);

				c = in.read();
			}

			row.add(cell.toString());
			return row;
		}

		@Override
		public void close() throws IOException
		{
			in.close();
		}
	}

	private static final class Writer implements SourceWriter
	{
		private final BufferedWriter out;
		private final char separator;

		Writer(Path file, char separator, List<String> header) throws IOException
		{
			this.out = Files.newBufferedWriter(file, StandardCharsets.UTF_8);
			this.separator = separator;
			write(new ArrayList<Object>(header));
		}

		@Override
		public void write(List<Object> row) throws IOException
		{
			for (int i = 0; i < row.size(); i++)
			{
				if (i > 0) out.write(separator);
				String text = row.get(i) != null ? String.valueOf(row.get(i)) : "";
				boolean quote = text.indexOf(separator) >= 0 || text.indexOf('"') >= 0 || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0;
				out.write(quote ? "\"" + text.replace("\"", "\"\"") + "\"" : text);
			}
			out.write("\r\n");
		}

		@Override
		public void close() throws IOException
		{
			out.close();
		}
	}
}
