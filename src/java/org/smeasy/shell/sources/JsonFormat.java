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

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import org.smeasy.core.http.Json;
import org.smeasy.shell.ShellException;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * JSON (type <code>json</code>), read and write.
 * <ul>
 * 	<li>read: the records are the elements of an array: the document itself, the array at
 * 	{@link SourceOptions#path()} (dotted, e.g. <code>data.items</code>), or else the first array member of the root
 * 	object (<code>result</code> of the ServiceNow Table API, <code>entries</code> of the AR REST API). Nested objects
 * 	are flattened with dotted names (<code>assigned_to.value</code>, <code>values.Short Description</code>), arrays
 * 	are kept as JSON text; the header is the union of the names, in order of appearance. The document is read in
 * 	memory;</li>
 * 	<li>write: an array of objects keyed by the header names; numbers and booleans keep their type, other values
 * 	are written as text.</li>
 * </ul>
 */
final class JsonFormat implements SourceFormat
{
	@Override
	public List<String> types()
	{
		return Collections.singletonList("json");
	}

	@Override
	public SourceReader reader(Source source, String type, SourceOptions options) throws IOException
	{
		JsonNode root;
		try (InputStream in = source.open())
		{
			root = Json.mapper().readTree(in);
		}
		catch (com.fasterxml.jackson.core.JsonProcessingException e)
		{
			throw new IOException("Not valid JSON: " + source.name() + ": " + e.getOriginalMessage(), e);
		}

		return new Reader(records(root, options.path(), source.name()), options);
	}

	@Override
	public SourceWriter writer(Path file, String type, List<String> header, SourceOptions options) throws IOException
	{
		return new Writer(file, header);
	}

	/**
	 * Find the record array of a document.
	 *
	 * @param root document
	 * @param path dotted path of the array, <code>null</code> to find it
	 * @param name source name, for messages
	 * @return record array
	 */
	static JsonNode records(JsonNode root, String path, String name)
	{
		JsonNode node = root;
		if (path != null && !path.isEmpty())
		{
			for (String part : path.split("\\.")) node = node.path(part);
		}
		else if (root != null && root.isObject())
		{
			for (JsonNode member : root)
			{
				if (member.isArray())
				{
					node = member;
					break;
				}
			}
		}

		if (node == null || !node.isArray())
		{
			throw new ShellException("No record array in " + name + (path != null ? " at '" + path + "'" : "") + " (option -path)");
		}
		return node;
	}

	/**
	 * Flatten a record: nested objects with dotted names, arrays as JSON text, null as empty text.
	 *
	 * @param record record
	 * @return values by name
	 */
	static Map<String, String> flatten(JsonNode record)
	{
		Map<String, String> values = new LinkedHashMap<>();
		if (record.isObject()) flatten("", record, values);
		else values.put("value", text(record));
		return values;
	}

	private static void flatten(String prefix, JsonNode node, Map<String, String> values)
	{
		Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
		while (fields.hasNext())
		{
			Map.Entry<String, JsonNode> field = fields.next();
			String name = prefix + field.getKey();
			if (field.getValue().isObject()) flatten(name + ".", field.getValue(), values);
			else values.put(name, text(field.getValue()));
		}
	}

	private static String text(JsonNode value)
	{
		if (value == null || value.isNull() || value.isMissingNode()) return "";
		if (value.isContainerNode()) return new String(Json.write(value), StandardCharsets.UTF_8);
		return value.asText();
	}

	private static final class Reader extends AbstractReader
	{
		private final List<Map<String, String>> records = new ArrayList<>();
		private final List<String> names;
		private int next;

		Reader(JsonNode array, SourceOptions options)
		{
			super(options);
			Set<String> union = new LinkedHashSet<>();
			for (JsonNode record : array)
			{
				Map<String, String> values = flatten(record);
				union.addAll(values.keySet());
				records.add(values);
			}
			this.names = new ArrayList<>(union);
		}

		@Override
		protected List<String> formatHeader()
		{
			return names;
		}

		@Override
		protected List<String> readRow()
		{
			if (next >= records.size()) return null;

			Map<String, String> record = records.get(next++);
			List<String> row = new ArrayList<>();
			for (String name : names) row.add(record.getOrDefault(name, ""));
			return row;
		}

		@Override
		public void close()
		{
			records.clear();
		}
	}

	private static final class Writer implements SourceWriter
	{
		private final OutputStream out;
		private final JsonGenerator json;
		private final List<String> header;

		Writer(Path file, List<String> header) throws IOException
		{
			this.out = Files.newOutputStream(file);
			this.json = Json.mapper().getFactory().createGenerator(out);
			this.json.useDefaultPrettyPrinter();
			this.header = new ArrayList<>(header);
			json.writeStartArray();
		}

		@Override
		public void write(List<Object> row) throws IOException
		{
			json.writeStartObject();
			for (int i = 0; i < header.size(); i++)
			{
				Object value = i < row.size() ? row.get(i) : null;
				json.writeFieldName(header.get(i));
				if (value == null) json.writeNull();
				else if (value instanceof Boolean) json.writeBoolean((Boolean) value);
				else if (value instanceof Integer || value instanceof Long) json.writeNumber(((Number) value).longValue());
				else if (value instanceof BigDecimal) json.writeNumber((BigDecimal) value);
				else if (value instanceof Double) json.writeNumber((Double) value);
				else json.writeString(String.valueOf(value));
			}
			json.writeEndObject();
		}

		@Override
		public void close() throws IOException
		{
			try
			{
				json.writeEndArray();
				json.close();
			}
			finally
			{
				out.close();
			}
		}
	}
}
