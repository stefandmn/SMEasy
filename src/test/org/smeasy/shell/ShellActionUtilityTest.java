package org.smeasy.shell;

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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The built-in actions on in-memory connectors <code>src</code> and <code>dst</code>.
 */
class ShellActionUtilityTest
{
	@TempDir
	Path dir;

	private final Shell shell = new Shell();
	private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
	private MemoryConnector src;
	private MemoryConnector dst;

	@BeforeEach
	void setUp()
	{
		src = MemoryConnector.reset("src").define("incident", "number!", "short_description", "state", "group").define("task", "parent", "note");
		dst = MemoryConnector.reset("dst").define("incident", "number!", "short_description", "state", "group", "correlation_id");
		for (int i = 1; i <= 5; i++) src.put("incident", "number", "INC" + i, "short_description", "item " + i, "state", i % 2 == 0 ? "2" : "1");
	}

	private String run(String... tokens)
	{
		bytes.reset();
		ShellContext context = new ShellContext(shell, MemoryConnector::get, () -> Arrays.asList("src", "dst"), new PrintStream(bytes, true), dir);
		shell.run(context, Arrays.asList(tokens));
		return bytes.toString(StandardCharsets.UTF_8);
	}

	private List<Map<String, Object>> records(MemoryConnector connector, String item)
	{
		return new java.util.ArrayList<>(connector.records(item).values());
	}

	@Test
	void exploreActions()
	{
		assertTrue(run("list").contains("memory"));
		String info = run("info", "src", "-details");
		assertTrue(info.contains("Product          : Memory") && info.contains("items | incident,task"), info);
		assertTrue(run("describe", "src", "incident").contains("short_description"));
		assertTrue(run("search", "src", "incident", "-Q", "state=2", "-select", "number,state", "-total").contains("2 item(s) of 2"));
		assertEquals("3", run("count", "src", "incident", "-q", "state=1").trim());
		assertTrue(run("read", "src", "incident", "0002").contains("short_description = item 2"));
		assertTrue(run("help").contains("import"));
		assertTrue(run("help", "data").contains("-match"));
		assertTrue(run("data", "-help").contains("-op create"));
		assertThrows(ShellException.class, () -> run("nope"));
		assertThrows(ShellException.class, () -> run("count", "nope", "incident"));
	}

	@Test
	void createUpdateDelete()
	{
		run("data", "-conn", "src", "-item", "incident", "-op", "create", "-D", "short_description=new one", "-D", "state=1");
		assertEquals(6, src.records("incident").size());

		String out = run("data", "-conn", "src", "-item", "incident", "-op", "update", "-Q", "state=2", "-D", "state=3",
				"-D", "short_description=${S.short_description} (closed)", "-report");
		assertTrue(out.contains("updated incident 0002"), out);
		assertTrue(out.contains("2 record(s) read, 2 processed, 0 error(s)"), out);
		assertEquals("item 4 (closed)", src.records("incident").get("0004").get("short_description"));

		run("data", "-conn", "src", "-item", "incident", "-op", "delete", "-q", "state=3");
		assertEquals(4, src.records("incident").size());

		out = run("data", "-conn", "src", "-item", "incident", "-op", "update", "-Q", "state=9", "-D", "state=1", "-createifnotexist", "-identifiedonly");
		assertTrue(out.contains("0 record(s) read, 0 processed"), out);
	}

	@Test
	void chunksLimitWhenAndTransform()
	{
		String out = run("data", "-conn", "src", "-item", "incident", "-op", "update", "-chunk", "2", "-limit", "4", "-Q", "group=NULL",
				"-D", "group=g1", "-when", "S.state == '1'", "-transform", "R.set('note_ignored', null); R.set('state', S.state + '0')");
		assertTrue(out.contains("4 record(s) read, 2 processed"), out);
		assertEquals("g1", src.records("incident").get("0001").get("group"));
		assertEquals("10", src.records("incident").get("0003").get("state"));
		assertNull(src.records("incident").get("0002").get("group"), "skipped by -when");
		assertNull(src.records("incident").get("0005").get("group"), "after -limit");
	}

	@Test
	void migrationMatchMergeAndValidate()
	{
		dst.put("incident", "short_description", "old", "correlation_id", "0001");

		String out = run("data", "-conn", "dst", "-item", "incident", "-source", "src", "-Q", "state=1", "-match", "correlation_id",
				"-match.q", "correlation_id=${S.$id}", "-op", "merge", "-D", "correlation_id=${S.$id}", "-report");
		assertTrue(out.contains("updated incident 0001"), out);
		assertTrue(out.contains("created incident"), out);
		assertEquals(3, dst.records("incident").size());
		assertEquals("item 1", dst.records("incident").get("0001").get("short_description"), "source values copied");
		assertFalse(dst.records("incident").get("0001").containsKey("number"), "read-only attributes not copied");

		out = run("data", "-conn", "dst", "-item", "incident", "-source", "src", "-match.q", "correlation_id=${S.$id}", "-op", "validate",
				"-display", "off", "-select", "number");
		assertEquals(2, out.lines().filter(line -> line.startsWith("off INC")).count(), out);
	}

	@Test
	void cursorRunsANestedActionPerRecord()
	{
		run("data", "-conn", "src", "-item", "incident", "-Q", "state=1", "-call", "data", "-call.item", "task", "-call.op", "create",
				"-call.D", "parent=${S.$id}", "-call.D", "note=${S.number}");

		List<Map<String, Object>> tasks = records(src, "task");
		assertEquals(3, tasks.size());
		assertEquals("INC1", tasks.get(0).get("note"));
		assertEquals("0001", tasks.get(0).get("parent"));
	}

	@Test
	void errorsStopUnlessForced()
	{
		assertThrows(ShellException.class, () -> run("data", "-conn", "src", "-item", "incident", "-op", "update", "-Q", "state=1", "-D", "x=${S.state"));
		assertThrows(ShellException.class, () -> run("data", "-conn", "src", "-item", "incident", "-op", "update", "-Q", "state=1", "-D", "x=${= 1 +* }"));
		String out = run("data", "-conn", "src", "-item", "incident", "-op", "update", "-Q", "state=1", "-D", "state=${S.state", "-force");
		assertTrue(out.contains("Error on record 0001: Missing '}'"), out);
		assertTrue(out.contains("3 record(s) read, 0 processed, 3 error(s)"), out);
		assertThrows(ShellException.class, () -> run("data", "-conn", "src", "-item", "incident", "-op", "explode"));
	}

	@Test
	void importCsvAndXml() throws IOException
	{
		Path csv = dir.resolve("in.csv");
		Files.writeString(csv, "﻿title,state\n\"Printer, floor 2\",1\n\"Say \"\"hi\"\"\",2\n,\n\"multi\nline\",1\n");
		String out = run("import", "-file", "in.csv", "-header", "-call", "data", "-conn", "dst", "-item", "incident", "-op", "create",
				"-D", "short_description=${F.title}", "-D", "state=${B}", "-when", "F.state != '2'");
		assertTrue(out.contains("import: 3 record(s) read, 2 processed"), out);
		assertEquals(Arrays.asList("Printer, floor 2", "multi\nline"),
				records(dst, "incident").stream().map(r -> r.get("short_description")).collect(java.util.stream.Collectors.toList()));

		Path xml = dir.resolve("in.xml");
		Files.writeString(xml, "<rows><row id=\"7\"><title>From XML</title></row><row id=\"8\"><title>Second</title><extra>x</extra></row></rows>");
		run("import", "-file", "in.xml", "-call", "data", "-conn", "dst", "-item", "incident", "-op", "create", "-D", "short_description=${F.title}",
				"-D", "correlation_id=${A}");
		assertEquals(4, dst.records("incident").size());
		assertEquals("8", records(dst, "incident").get(3).get("correlation_id"));
	}

	@Test
	void exportAndImportExcelAndJson() throws IOException
	{
		String out = run("export", "src", "incident", "-file", "out.xlsx", "-select", "number,short_description", "-Q", "state=1");
		assertTrue(out.contains("3 item(s) written"), out);

		run("import", "-file", "out.xlsx", "-header", "-call", "data", "-conn", "dst", "-item", "incident", "-op", "create",
				"-D", "correlation_id=${F.$id}", "-D", "short_description=${C}");
		assertEquals("item 3", records(dst, "incident").get(1).get("short_description"));
		assertEquals("0003", records(dst, "incident").get(1).get("correlation_id"));

		run("export", "src", "incident", "-file", "out.json", "-select", "number", "-limit", "2");
		String json = Files.readString(dir.resolve("out.json"));
		assertTrue(json.contains("\"$id\" : \"0001\"") && json.contains("\"number\" : \"INC2\"") && !json.contains("INC3"), json);

		run("export", "src", "incident", "-file", "out.csv", "-select", "short_description");
		assertTrue(Files.readString(dir.resolve("out.csv")).startsWith("$id,short_description\r\n0001,item 1\r\n"));
	}

	@Test
	void jobFileWithOverrides() throws IOException
	{
		Files.writeString(dir.resolve("job.properties"), "action = data\nconn = src\nitem = incident\nop = update\nQ.state = 2\nD.group = from-job\n");
		String out = run("run", "job.properties", "-limit", "1");
		assertTrue(out.contains("Job job.properties: data"), out);
		assertEquals("from-job", src.records("incident").get("0002").get("group"));
		assertNull(src.records("incident").get("0004").get("group"), "-limit given on the command line");
	}

	@Test
	void flowPassesResultsToTheNextSteps() throws IOException
	{
		src.define("sys_user", "email", "name");
		String ana = src.put("sys_user", "email", "ana@example.com", "name", "Ana");

		Files.writeString(dir.resolve("flow.properties"), String.join("\n",
				"action = flow",
				"steps = caller, ticket, again, broken, report",
				"caller.action = search",
				"caller.conn = src",
				"caller.item = sys_user",
				"caller.Q.email = ${email}",
				"ticket.action = data",
				"ticket.when = caller.count == 1",
				"ticket.set.title = Request for ${caller.first.name}",
				"ticket.conn = src",
				"ticket.item = task",
				"ticket.op = create",
				"ticket.D.parent = ${caller.first.$id}",
				"ticket.D.note = ${title}",
				"again.action = data",
				"again.when = caller.count == 0",
				"again.conn = src",
				"again.item = task",
				"again.op = create",
				"broken.action = data",
				"broken.onerror = continue",
				"broken.conn = nope",
				"broken.item = task",
				"broken.op = create",
				"report.action = count",
				"report.conn = src",
				"report.item = task",
				"report.q = parent=${caller.items.0.$id}") + "\n");

		String out = run("run", "flow.properties", "-email", "ana@example.com");

		List<Map<String, Object>> tasks = records(src, "task");
		assertEquals(1, tasks.size(), out);
		assertEquals("Request for Ana", tasks.get(0).get("note"));
		assertEquals(ana, tasks.get(0).get("parent"), "id of the first search result");
		assertTrue(out.matches("(?s).*again\\s*\\|\\s*data\\s*\\|\\s*skipped.*"), out);
		assertTrue(out.matches("(?s).*broken\\s*\\|\\s*data\\s*\\|\\s*failed.*"), out);
		assertTrue(out.matches("(?s).*report\\s*\\|\\s*count\\s*\\|\\s*done\\s*\\|\\s*1.*"), out);
		assertTrue(out.contains("flow: 5 step(s)"), out);

		Files.writeString(dir.resolve("stop.properties"), "action = flow\nsteps = broken\nbroken.action = count\nbroken.conn = nope\nbroken.item = x\n");
		assertThrows(ShellException.class, () -> run("run", "stop.properties"));
	}

	@Test
	void commandLineWithConnectorFiles() throws IOException
	{
		Files.writeString(dir.resolve("src.properties"), "type = memory\nname = src\nurl = memory://src\n");
		Files.writeString(dir.resolve("notes.properties"), "something = else\n");

		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ByteArrayOutputStream err = new ByteArrayOutputStream();
		assertEquals(0, SMEasyShell.run(Arrays.asList("-config", dir.toString(), "count", "src", "incident"), new PrintStream(out, true), new PrintStream(err, true)));
		assertEquals("5", out.toString(StandardCharsets.UTF_8).trim());

		assertEquals(2, SMEasyShell.run(Arrays.asList("-config", dir.toString(), "count", "notes", "incident"), new PrintStream(out, true), new PrintStream(err, true)));
		assertTrue(err.toString(StandardCharsets.UTF_8).contains("Unknown connector 'notes'; known: [src]"));
	}

	@Test
	void commandLineConfigFromTheHome() throws IOException
	{
		Path conf = Files.createDirectories(dir.resolve("home").resolve(SMEasyShell.CONF));
		Files.writeString(conf.resolve(SMEasyShell.DEFAULT_CONFIG), "type = memory\nname = src\nurl = memory://src\n");
		Files.writeString(conf.resolve("pdi.properties"), "type = memory\nname = dst\nurl = memory://dst\n");

		String previous = System.getProperty("smeasy.home");
		System.setProperty("smeasy.home", dir.resolve("home").toString());
		try
		{
			assertEquals(conf, SMEasyShell.conf());
			assertEquals(conf.resolve("pdi.properties"), SMEasyShell.config(conf, "pdi"));
			assertEquals(conf.resolve("pdi.properties"), SMEasyShell.config(conf, "pdi.properties"));
			assertEquals(dir.resolve("x.properties"), SMEasyShell.config(conf, dir.resolve("x.properties").toString()));

			ByteArrayOutputStream out = new ByteArrayOutputStream();
			PrintStream print = new PrintStream(out, true);
			assertEquals(0, SMEasyShell.run(Arrays.asList("count", "src", "incident"), print, print), out::toString);
			assertEquals(0, SMEasyShell.run(Arrays.asList("-config", "pdi", "count", "dst", "incident"), print, print), out::toString);
			assertEquals(2, SMEasyShell.run(Arrays.asList("-config", "pdi", "count", "src", "incident"), print, print));
		}
		finally
		{
			if (previous == null) System.clearProperty("smeasy.home");
			else System.setProperty("smeasy.home", previous);
		}
	}

	@Test
	void defaultConnectorWhenTheConnectorIsLeftOut() throws IOException
	{
		Files.writeString(dir.resolve("default.properties"), "type = memory\nname = src\nurl = memory://src\n");

		ByteArrayOutputStream out = new ByteArrayOutputStream();
		PrintStream print = new PrintStream(out, true);
		String config = dir.resolve("default.properties").toString();

		assertEquals(0, SMEasyShell.run(Arrays.asList("-config", config, "count", "incident"), print, print), out::toString);
		assertEquals("5", out.toString(StandardCharsets.UTF_8).trim());

		out.reset();
		assertEquals(0, SMEasyShell.run(Arrays.asList("-config", config, "count", "src", "incident"), print, print), out::toString);
		assertEquals("5", out.toString(StandardCharsets.UTF_8).trim());

		out.reset();
		assertEquals(0, SMEasyShell.run(Arrays.asList("-config", config, "count", "-item", "incident"), print, print), out::toString);
		assertEquals("5", out.toString(StandardCharsets.UTF_8).trim());

		assertEquals(2, SMEasyShell.run(Arrays.asList("-config", config, "count", "srx", "incident"), print, print));
		assertEquals(0, SMEasyShell.run(Arrays.asList("-config", config, "info"), print, print), out::toString);
	}

	@Test
	void connectorFileAsConnectorAndConfigAnywhere() throws IOException
	{
		Path conf = Files.createDirectories(dir.resolve("home2").resolve(SMEasyShell.CONF));
		Files.writeString(conf.resolve("demo.properties"), "type = memory\nname = src\nurl = memory://src\n");

		String previous = System.getProperty("smeasy.home");
		System.setProperty("smeasy.home", dir.resolve("home2").toString());
		try
		{
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			PrintStream print = new PrintStream(out, true);

			assertEquals(0, SMEasyShell.run(Arrays.asList("count", "demo", "incident"), print, print), out::toString);
			assertEquals("5", out.toString(StandardCharsets.UTF_8).trim());

			out.reset();
			assertEquals(0, SMEasyShell.run(Arrays.asList("count", "incident", "-conn", "demo"), print, print), out::toString);
			assertEquals("5", out.toString(StandardCharsets.UTF_8).trim());

			out.reset();
			assertEquals(0, SMEasyShell.run(Arrays.asList("count", "src", "incident", "-config", "demo"), print, print), out::toString);
			assertEquals("5", out.toString(StandardCharsets.UTF_8).trim());

			out.reset();
			assertEquals(0, SMEasyShell.run(Arrays.asList("count", conf.resolve("demo.properties").toString(), "incident"), print, print), out::toString);
			assertEquals("5", out.toString(StandardCharsets.UTF_8).trim());
		}
		finally
		{
			if (previous == null) System.clearProperty("smeasy.home");
			else System.setProperty("smeasy.home", previous);
		}
	}
}
