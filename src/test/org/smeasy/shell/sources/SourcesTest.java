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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.smeasy.core.api.Connector;
import org.smeasy.core.api.config.AuthConfig;
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.config.RetryPolicy;
import org.smeasy.core.http.TestServer.Reply;
import org.smeasy.core.http.TestServer;
import org.smeasy.shell.MemoryConnector;
import org.smeasy.shell.Shell;
import org.smeasy.shell.ShellContext;
import org.smeasy.shell.ShellException;
import org.smeasy.snow.ServiceNowConnector;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Sources (file, URL, connector API), the reader template, the JSON reader and the format registry.
 */
class SourcesTest
{
	private static final String TABLE = "{\"result\":[{\"number\":\"INC1\",\"assigned_to\":{\"link\":\"x\",\"value\":\"u1\"},\"tags\":[\"a\",\"b\"]},"
			+ "{\"number\":\"INC2\",\"assigned_to\":\"\",\"priority\":\"1\"}]}";

	@TempDir
	Path dir;

	private TestServer server;
	private ServiceNowConnector snow;
	private ShellContext context;

	@BeforeEach
	void start() throws IOException
	{
		server = new TestServer();
		snow = ServiceNowConnector.create(ConnectorConfig.builder().name("pdi").type("snow").url(server.url()).auth(AuthConfig.basic("admin", "pw"))
				.timeout(Duration.ofSeconds(5)).retry(RetryPolicy.disabled()).build());
		context = new ShellContext(new Shell(), name -> name.equals("pdi") ? snow : null, () -> Collections.singletonList("pdi"),
				new PrintStream(new ByteArrayOutputStream(), true), dir);
	}

	@AfterEach
	void stop()
	{
		snow.close();
		server.close();
	}

	private static List<List<String>> rows(SourceReader reader) throws IOException
	{
		List<List<String>> rows = new ArrayList<>();
		for (List<String> row = reader.next(); row != null; row = reader.next()) rows.add(row);
		return rows;
	}

	@Test
	void templateHandlesHeaderEmptyRowsSkipAndLimit() throws IOException
	{
		Files.writeString(dir.resolve("data.txt"), "﻿a;b\n1;x\n\n;\n2;y\n3;z\n4;w\n");

		try (SourceReader reader = Sources.reader(Sources.resolve("data.txt", context), new SourceOptions(null, true, ";", null, null, null, 1, 2)))
		{
			assertEquals(Arrays.asList("a", "b"), reader.header(), "header without the byte order mark");
			assertEquals(Arrays.asList("2", "y"), reader.next(), "empty rows ignored, first data row skipped");
			assertEquals(5, reader.row());
			assertEquals(Arrays.asList("3", "z"), reader.next());
			assertNull(reader.next(), "limit 2");
		}
	}

	@Test
	void jsonFromAConnectorApiIsFlattened() throws IOException
	{
		server.on("/api/now/table/incident", request -> Reply.json(200, TABLE));

		Source source = Sources.resolve("pdi:/api/now/table/incident?sysparm_query=active%3Dtrue&sysparm_limit=2", context);
		assertEquals("json", Sources.type(source, null), "type from the content type");
		try (SourceReader reader = Sources.reader(source, SourceOptions.DEFAULT))
		{
			// an empty reference is "" in ServiceNow: the record has a plain assigned_to column next to the flattened ones
			assertEquals(Arrays.asList("number", "assigned_to.link", "assigned_to.value", "tags", "assigned_to", "priority"), reader.header());
			List<List<String>> rows = rows(reader);
			assertEquals(Arrays.asList("INC1", "x", "u1", "[\"a\",\"b\"]", "", ""), rows.get(0));
			assertEquals(Arrays.asList("INC2", "", "", "", "", "1"), rows.get(1));
		}

		TestServer.Request request = server.requests("/api/now/table/incident").get(0);
		assertTrue(request.rawQuery().contains("sysparm_query=active%3Dtrue"), request.rawQuery());
		assertTrue(request.header("Authorization").startsWith("Basic "), "authentication of the connector");
	}

	@Test
	void xmlAndJsonFromAUrl() throws IOException
	{
		server.on("/export/assets.xml", request -> new Reply(200, Map.of("Content-Type", "application/xml"),
				"<rows><row id=\"1\"><name>Printer</name></row><row id=\"2\"><name>Router</name></row></rows>".getBytes(StandardCharsets.UTF_8), 0));
		server.on("/feed", request -> Reply.json(200, "{\"data\":{\"items\":[{\"id\":7},{\"id\":8}]},\"other\":[1]}"));

		try (SourceReader reader = Sources.reader(Sources.resolve(server.url() + "/export/assets.xml", context), SourceOptions.DEFAULT))
		{
			assertEquals(Arrays.asList("id", "name"), reader.header());
			assertEquals(Arrays.asList(Arrays.asList("1", "Printer"), Arrays.asList("2", "Router")), rows(reader));
		}

		SourceOptions path = new SourceOptions(null, false, null, null, null, "data.items", 0, 0);
		try (SourceReader reader = Sources.reader(Sources.resolve(server.url() + "/feed", context), path))
		{
			assertEquals(Arrays.asList(Arrays.asList("7"), Arrays.asList("8")), rows(reader));
		}

		server.on("/missing", request -> Reply.status(404));
		assertThrows(IOException.class, () -> Sources.reader(Sources.resolve(server.url() + "/missing.csv", context), SourceOptions.DEFAULT).next());
		assertThrows(ShellException.class, () -> Sources.reader(Sources.resolve(server.url() + "/feed", context),
				new SourceOptions(null, false, null, null, null, "data.none", 0, 0)));
	}

	@Test
	void importFromAConnectorApi() throws IOException
	{
		server.on("/api/now/table/incident", request -> Reply.json(200, TABLE));
		MemoryConnector target = MemoryConnector.reset("dst").define("incident", "number", "assignee");
		ShellContext both = new ShellContext(new Shell(), name -> name.equals("pdi") ? snow : MemoryConnector.get(name), () -> Arrays.asList("pdi", "dst"),
				new PrintStream(new ByteArrayOutputStream(), true), dir);

		both.shell().run(both, Arrays.asList("import", "-file", "pdi:/api/now/table/incident", "-call", "data", "-config", "dst", "-item", "incident",
				"-op", "create", "-D", "number=${F.number}", "-D", "assignee=${F.assigned_to.value}"));

		List<Map<String, Object>> records = new ArrayList<>(target.records("incident").values());
		assertEquals(2, records.size());
		assertEquals("u1", records.get(0).get("assignee"));
	}

	@Test
	void registeredFormatsAndUnsupportedTypes() throws IOException
	{
		Sources.register(new SourceFormat()
		{
			@Override
			public List<String> types()
			{
				return Collections.singletonList("fixed");
			}

			@Override
			public SourceReader reader(Source source, String type, SourceOptions options) throws IOException
			{
				List<String> lines = new ArrayList<>(Arrays.asList(new String(source.open().readAllBytes(), StandardCharsets.UTF_8).split("\n")));
				return new AbstractReader(options)
				{
					@Override
					protected List<String> readRow()
					{
						if (lines.isEmpty()) return null;
						String line = lines.remove(0);
						return Arrays.asList(line.substring(0, 3).trim(), line.substring(3).trim());
					}

					@Override
					public void close()
					{
						// nothing to release
					}
				};
			}
		});

		Files.writeString(dir.resolve("data.fixed"), "AB 123\nCD 456\n");
		try (SourceReader reader = Sources.reader(Sources.resolve("data.fixed", context), SourceOptions.DEFAULT))
		{
			assertEquals(Arrays.asList("AB", "123"), reader.next());
		}

		assertTrue(Sources.formats().size() >= 5);
		assertThrows(ShellException.class, () -> Sources.writer(dir.resolve("a.xml"), Arrays.asList("x"), SourceOptions.DEFAULT), "xml is read only");
		assertThrows(ShellException.class, () -> Sources.reader(Source.file(dir.resolve("a.bin")), new SourceOptions("bin", false, null, null, null, null, 0, 0)));

		Connector memory = MemoryConnector.reset("mem");
		assertThrows(ShellException.class, () -> Sources.api(memory, "/x"), "no HTTP API");
	}
}
