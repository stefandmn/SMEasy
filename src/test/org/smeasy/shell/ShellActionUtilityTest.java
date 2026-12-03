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
		String info = run("info", "-config", "src", "-details");
		assertTrue(info.contains("Product          : Memory") && info.contains("items | incident,task"), info);
		assertTrue(run("describe", "incident", "-config", "src").contains("short_description"));
		assertTrue(run("search", "incident", "-config", "src", "-Q", "state=2", "-select", "number,state", "-total").contains("2 item(s) of 2"));
		assertEquals("3", run("count", "incident", "-config", "src", "-q", "state=1").trim());
		assertTrue(run("read", "incident", "0002", "-config", "src").contains("short_description = item 2"));
		assertTrue(run("help").contains("import"));
		assertTrue(run("help", "data").contains("-match"));
		assertTrue(run("data", "-help").contains("-op create"));
		assertThrows(ShellException.class, () -> run("nope"));
		assertThrows(ShellException.class, () -> run("count", "incident", "-config", "nope"));
		assertThrows(ShellException.class, () -> run("count", "src", "incident"), "the connector is never positional");
		assertThrows(ShellException.class, () -> run("package", "list", "-config", "src"), "no packages on this connector");
		assertTrue(run("help", "package").contains("export <name|id>"));
		String version = run("version");
		assertTrue(version.startsWith("SMEasy Runtime ") && version.contains("built") && version.contains("Java"), version);
	}

	@Test
	void progressReport()
	{
		String out = run("data", "-config", "src", "-item", "incident", "-op", "update", "-Q", "group=NULL", "-D", "group=g1", "-progress", "-progress.every", "2");
		assertTrue(out.contains("data incident: 2 read, 2 processed (2 updated), 0 error(s)"), out);
		assertTrue(out.contains("data incident: 4 read, 4 processed (4 updated), 0 error(s)"), out);
		assertFalse(out.contains("data incident: 5 read"), "every 2 records only: " + out);
		assertTrue(out.contains("/min"), out);

		assertFalse(run("data", "-config", "src", "-item", "incident", "-op", "update", "-Q", "group=g1", "-D", "group=g2").contains("processed ("),
				"no report without -progress");
	}

	@Test
	void createUpdateDelete()
	{
		run("data", "-config", "src", "-item", "incident", "-op", "create", "-D", "short_description=new one", "-D", "state=1");
		assertEquals(6, src.records("incident").size());

		String out = run("data", "-config", "src", "-item", "incident", "-op", "update", "-Q", "state=2", "-D", "state=3",
				"-D", "short_description=${S.short_description} (closed)", "-report");
		assertTrue(out.contains("updated incident 0002"), out);
		assertTrue(out.contains("2 record(s) read, 2 processed, 0 error(s)"), out);
		assertEquals("item 4 (closed)", src.records("incident").get("0004").get("short_description"));

		run("data", "-config", "src", "-item", "incident", "-op", "delete", "-q", "state=3");
		assertEquals(4, src.records("incident").size());

		out = run("data", "-config", "src", "-item", "incident", "-op", "update", "-Q", "state=9", "-D", "state=1", "-createifnotexist", "-identifiedonly");
		assertTrue(out.contains("0 record(s) read, 0 processed"), out);
	}

	@Test
	void chunksLimitWhenAndTransform()
	{
		String out = run("data", "-config", "src", "-item", "incident", "-op", "update", "-chunk", "2", "-limit", "4", "-Q", "group=NULL",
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

		String out = run("data", "-config", "dst", "-item", "incident", "-source", "src", "-Q", "state=1", "-match", "correlation_id",
				"-match.q", "correlation_id=${S.$id}", "-op", "merge", "-D", "correlation_id=${S.$id}", "-report");
		assertTrue(out.contains("updated incident 0001"), out);
		assertTrue(out.contains("created incident"), out);
		assertEquals(3, dst.records("incident").size());
		assertEquals("item 1", dst.records("incident").get("0001").get("short_description"), "source values copied");
		assertFalse(dst.records("incident").get("0001").containsKey("number"), "read-only attributes not copied");

		out = run("data", "-config", "dst", "-item", "incident", "-source", "src", "-match.q", "correlation_id=${S.$id}", "-op", "validate",
				"-display", "off", "-select", "number");
		assertEquals(2, out.lines().filter(line -> line.startsWith("off INC")).count(), out);
	}

	@Test
	void cursorRunsANestedActionPerRecord()
	{
		run("data", "-config", "src", "-item", "incident", "-Q", "state=1", "-call", "data", "-call.item", "task", "-call.op", "create",
				"-call.D", "parent=${S.$id}", "-call.D", "note=${S.number}");

		List<Map<String, Object>> tasks = records(src, "task");
		assertEquals(3, tasks.size());
		assertEquals("INC1", tasks.get(0).get("note"));
		assertEquals("0001", tasks.get(0).get("parent"));
	}

	@Test
	void errorsStopUnlessForced()
	{
		assertThrows(ShellException.class, () -> run("data", "-config", "src", "-item", "incident", "-op", "update", "-Q", "state=1", "-D", "x=${S.state"));
		assertThrows(ShellException.class, () -> run("data", "-config", "src", "-item", "incident", "-op", "update", "-Q", "state=1", "-D", "x=${= 1 +* }"));
		String out = run("data", "-config", "src", "-item", "incident", "-op", "update", "-Q", "state=1", "-D", "state=${S.state", "-force");
		assertTrue(out.contains("Error on record 0001: Missing '}'"), out);
		assertTrue(out.contains("3 record(s) read, 0 processed, 3 error(s)"), out);
		assertThrows(ShellException.class, () -> run("data", "-config", "src", "-item", "incident", "-op", "explode"));
	}

	@Test
	void importCsvAndXml() throws IOException
	{
		Path csv = dir.resolve("in.csv");
		Files.writeString(csv, "﻿title,state\n\"Printer, floor 2\",1\n\"Say \"\"hi\"\"\",2\n,\n\"multi\nline\",1\n");
		String out = run("import", "-file", "in.csv", "-header", "-call", "data", "-config", "dst", "-item", "incident", "-op", "create",
				"-D", "short_description=${F.title}", "-D", "state=${B}", "-when", "F.state != '2'");
		assertTrue(out.contains("import: 3 record(s) read, 2 processed"), out);
		assertEquals(Arrays.asList("Printer, floor 2", "multi\nline"),
				records(dst, "incident").stream().map(r -> r.get("short_description")).collect(java.util.stream.Collectors.toList()));

		Path xml = dir.resolve("in.xml");
		Files.writeString(xml, "<rows><row id=\"7\"><title>From XML</title></row><row id=\"8\"><title>Second</title><extra>x</extra></row></rows>");
		run("import", "-file", "in.xml", "-call", "data", "-config", "dst", "-item", "incident", "-op", "create", "-D", "short_description=${F.title}",
				"-D", "correlation_id=${A}");
		assertEquals(4, dst.records("incident").size());
		assertEquals("8", records(dst, "incident").get(3).get("correlation_id"));
	}

	@Test
	void exportAndImportExcelAndJson() throws IOException
	{
		String out = run("export", "incident", "-config", "src", "-file", "out.xlsx", "-select", "number,short_description", "-Q", "state=1");
		assertTrue(out.contains("3 item(s) written"), out);

		run("import", "-file", "out.xlsx", "-header", "-call", "data", "-config", "dst", "-item", "incident", "-op", "create",
				"-D", "correlation_id=${F.$id}", "-D", "short_description=${C}");
		assertEquals("item 3", records(dst, "incident").get(1).get("short_description"));
		assertEquals("0003", records(dst, "incident").get(1).get("correlation_id"));

		run("export", "incident", "-config", "src", "-file", "out.json", "-select", "number", "-limit", "2");
		String json = Files.readString(dir.resolve("out.json"));
		assertTrue(json.contains("\"$id\" : \"0001\"") && json.contains("\"number\" : \"INC2\"") && !json.contains("INC3"), json);

		run("export", "incident", "-config", "src", "-file", "out.csv", "-select", "short_description");
		assertTrue(Files.readString(dir.resolve("out.csv")).startsWith("$id,short_description\r\n0001,item 1\r\n"));
	}

	@Test
	void jobFileWithOverrides() throws IOException
	{
		Files.writeString(dir.resolve("job.properties"), "action = data\nconfig = src\nitem = incident\nop = update\nQ.state = 2\nD.group = from-job\n");
		String out = run("run", "job.properties", "-limit", "1");
		assertTrue(out.contains("Job job.properties: data"), out);
		assertEquals("from-job", src.records("incident").get("0002").get("group"));
		assertNull(src.records("incident").get("0004").get("group"), "-limit given on the command line");
	}

	@Test
	void jobsByNameFromTheJobFolder() throws IOException
	{
		Files.createDirectories(dir.resolve("jobs"));
		Files.writeString(dir.resolve("jobs/close.properties"), "# Close the state 2 incidents\naction = data\nconfig = src\nitem = incident\nop = update\n"
				+ "Q.state = 2\nD.group = closed-by-job\n");
		Files.writeString(dir.resolve("jobs/count.properties"), "description = number of incidents\naction = count\nitem = incident\nconfig = src\n");

		String list = run("run");
		assertTrue(list.contains("close") && list.contains("Close the state 2 incidents"), "description from the first comment: " + list);
		assertTrue(list.contains("number of incidents") && list.contains("2 job(s)"), list);

		run("run", "close");
		assertEquals("closed-by-job", src.records("incident").get("0002").get("group"), "close = jobs/close.properties");
		assertTrue(run("run", "count.properties").contains("5"), "the name with its extension, description not given to the action");
		assertThrows(java.io.UncheckedIOException.class, () -> run("run", "nope"));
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
				"caller.config = src",
				"caller.item = sys_user",
				"caller.Q.email = ${email}",
				"ticket.action = data",
				"ticket.when = caller.count == 1",
				"ticket.set.title = Request for ${caller.first.name}",
				"ticket.config = src",
				"ticket.item = task",
				"ticket.op = create",
				"ticket.D.parent = ${caller.first.$id}",
				"ticket.D.note = ${title}",
				"again.action = data",
				"again.when = caller.count == 0",
				"again.config = src",
				"again.item = task",
				"again.op = create",
				"broken.action = data",
				"broken.onerror = continue",
				"broken.config = nope",
				"broken.item = task",
				"broken.op = create",
				"report.action = count",
				"report.config = src",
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

		Files.writeString(dir.resolve("stop.properties"), "action = flow\nsteps = broken\nbroken.action = count\nbroken.config = nope\nbroken.item = x\n");
		assertThrows(ShellException.class, () -> run("run", "stop.properties"));
	}

	@Test
	void commandLineConnectorFiles() throws IOException
	{
		Path home = dir.resolve("home");
		Path conf = Files.createDirectories(home.resolve(SMEasyShell.CONF));
		Files.writeString(conf.resolve("src.properties"), "type = memory\nname = ignored\nurl = memory://x\n");
		Files.writeString(conf.resolve("notes.properties"), "something = else\n");
		Path elsewhere = Files.writeString(dir.resolve("demo.properties"), "type = memory\nurl = memory://x\n");
		copyOfSrc("demo");

		String previous = System.getProperty("smeasy.home");
		System.setProperty("smeasy.home", home.toString());
		try
		{
			assertEquals(conf, SMEasyShell.folder());
			assertEquals(conf.resolve("src.properties"), SMEasyShell.config(conf, "src"));
			assertEquals(elsewhere, SMEasyShell.config(conf, elsewhere.toString()));

			assertEquals("5", cli(0, "count", "incident"), "the only connector of conf/ is the default one");
			assertEquals("5", cli(0, "count", "incident", "-config", "src"));
			assertEquals("5", cli(0, "count", "incident", "-config", elsewhere.toString()));
			assertTrue(cli(0, "list").contains("src"));
			assertFalse(cli(0, "list").contains("notes"), "a file without type is no connector");

			assertTrue(cli(2, "count", "src", "incident").contains("Too many arguments for count [src, incident]"));
			assertTrue(cli(2, "count", "incident", "-config", "notes").contains("Unknown connector 'notes'"));
			assertEquals("5", cli(0, "-config", "src", "count", "incident"), "-config may come before the action");

			Files.writeString(conf.resolve(SMEasyShell.DEFAULT_CONFIG), "type = memory\nurl = memory://x\n");
			copyOfSrc("default");
			MemoryConnector.get("default").put("incident", "number", "INC6");
			assertEquals("6", cli(0, "count", "incident"), "default.properties is the default connector");
		}
		finally
		{
			if (previous == null) System.clearProperty("smeasy.home");
			else System.setProperty("smeasy.home", previous);
		}
	}

	/** Run the command line, check its exit code and return what it printed (output and errors). */
	private static String cli(int exit, String... args)
	{
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		PrintStream print = new PrintStream(out, true);
		String text;

		int code = SMEasyShell.run(Arrays.asList(args), print, print);
		text = out.toString(StandardCharsets.UTF_8).trim();
		assertEquals(exit, code, text);

		return text;
	}

	/** A memory connector of this name with the incidents of src (the connector name is the name of its file). */
	private static void copyOfSrc(String name)
	{
		MemoryConnector copy = MemoryConnector.reset(name).define("incident", "number!", "short_description", "state", "group");
		for (int i = 1; i <= 5; i++) copy.put("incident", "number", "INC" + i, "short_description", "item " + i, "state", i % 2 == 0 ? "2" : "1");
	}
}
