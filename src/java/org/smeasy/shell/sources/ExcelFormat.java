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

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.smeasy.shell.ShellException;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Excel workbooks with Apache POI (optional libraries): <code>xls</code> and <code>xlsx</code> read as formatted cell
 * texts (as shown by Excel; a workbook from a URL is read in memory), <code>xlsx</code> written with a streaming
 * workbook. POI is used only by the nested reader and writer, so this format loads without POI and reports its
 * absence when a source is opened.
 */
final class ExcelFormat implements SourceFormat
{
	@Override
	public List<String> types()
	{
		return Arrays.asList("xlsx", "xls");
	}

	@Override
	public SourceReader reader(Source source, String type, SourceOptions options) throws IOException
	{
		try
		{
			return new Reader(source, options);
		}
		catch (NoClassDefFoundError e)
		{
			throw poi(e);
		}
	}

	@Override
	public SourceWriter writer(Path file, String type, List<String> header, SourceOptions options)
	{
		if (!type.equals("xlsx")) throw new ShellException("Excel files are written as xlsx, not " + type);
		try
		{
			return new Writer(file, header);
		}
		catch (NoClassDefFoundError e)
		{
			throw poi(e);
		}
	}

	private static ShellException poi(NoClassDefFoundError e)
	{
		return new ShellException("Excel files need Apache POI on the class path (libs/optional)", e);
	}

	private static final class Reader extends AbstractReader
	{
		private final Workbook workbook;
		private final Sheet sheet;
		private final DataFormatter formatter = new DataFormatter();
		private int index;

		Reader(Source source, SourceOptions options) throws IOException
		{
			super(options);
			try (InputStream in = source.open())
			{
				this.workbook = WorkbookFactory.create(in);
			}

			String name = options.sheet();
			Sheet found;
			if (name == null) found = workbook.getSheetAt(0);
			else if (name.chars().allMatch(Character::isDigit)) found = workbook.getSheetAt(Integer.parseInt(name) - 1);
			else found = workbook.getSheet(name);
			if (found == null)
			{
				workbook.close();
				throw new ShellException("No sheet '" + name + "' in " + source.name());
			}

			this.sheet = found;
			this.index = sheet.getFirstRowNum();
		}

		@Override
		protected List<String> readRow()
		{
			if (index > sheet.getLastRowNum()) return null;

			Row row = sheet.getRow(index++);
			List<String> cells = new ArrayList<>();
			if (row == null) return cells;

			for (int i = 0; i < row.getLastCellNum(); i++)
			{
				Cell cell = row.getCell(i);
				cells.add(cell != null ? formatter.formatCellValue(cell) : "");
			}
			return cells;
		}

		@Override
		public void close() throws IOException
		{
			workbook.close();
		}
	}

	private static final class Writer implements SourceWriter
	{
		private final Path file;
		private final SXSSFWorkbook workbook = new SXSSFWorkbook(100);
		private final Sheet sheet;
		private int index;

		Writer(Path file, List<String> header)
		{
			this.file = file;
			this.sheet = workbook.createSheet("data");
			write(new ArrayList<Object>(header));
		}

		@Override
		public void write(List<Object> values)
		{
			Row row = sheet.createRow(index++);
			for (int i = 0; i < values.size(); i++)
			{
				Object value = values.get(i);
				if (value == null) continue;

				Cell cell = row.createCell(i);
				if (value instanceof Integer || value instanceof Long || value instanceof Double || value instanceof BigDecimal)
				{
					cell.setCellValue(((Number) value).doubleValue());
				}
				else if (value instanceof Boolean) cell.setCellValue((Boolean) value);
				else cell.setCellValue(String.valueOf(value));
			}
		}

		@Override
		public void close() throws IOException
		{
			try (OutputStream out = Files.newOutputStream(file))
			{
				workbook.write(out);
			}
			finally
			{
				workbook.close();
			}
		}
	}
}
