package org.smeasy.shell;

/*
 * Copyright (c) 2026-2027 SMEasy Runtime
 *
 * This library, SMEasy Runtime and API for ServiceNow and BMC Helix,
 * is free software ("Licensed Software"); you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software Foundation;
 * either version 3 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * including but not limited to, the implied warranty of MERCHANTABILITY, NONINFRINGEMENT,
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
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

		assertFalse(run("data", "-config", "src", "-item", "incident", "-op", "update", "-Q", "group=g1", "-D", "group=g2").contains("processed ("),
				"no report without -progress");
	}

	@Test
	void criteriaValuesWrittenOnCreate()
	{
		run("data", "-config", "src", "-item", "incident", "-op", "update", "-createifnotexist", "-qvalues",
				"-Q", "number=INC9", "-Q", "group=g9", "-Q", "state=NULL", "-D", "group=g7", "-D", "short_description=from Q");
		Map<String, Object> created = null;
		for (Map<String, Object> record : src.records("incident").values())
		{
			if ("INC9".equals(record.get("number"))) created = record;
		}
		assertNotNull(created, "created with the value of -Q number");
		assertEquals("g7", created.get("group"), "-D wins over -Q");
		assertEquals("from Q", created.get("short_description"));
		assertNull(created.get("state"), "NULL not written");

		int before = src.records("incident").size();
		run("data", "-config", "src", "-item", "incident", "-op", "update", "-createifnotexist", "-Q", "number=INC8", "-D", "short_description=no Q");
		assertEquals(before + 1, src.records("incident").size());
		for (Map<String, Object> record : src.records("incident").values())
		{
			assertNotEquals("INC8", record.get("number"), "without -qvalues the -Q values are not written");
		}
	}

	@Test
	void mergeOptionsNeedAConnectorWithMergeSupport()
	{
		RuntimeException e = assertThrows(RuntimeException.class,
				() -> run("data", "-config", "src", "-item", "incident", "-op", "merge", "-keys", "number", "-D", "number=INC7", "-merge.type", "dupmerge"));
		assertTrue(e.getMessage().contains("the connector has no merge options"), e.getMessage());
	}

	@Test
	void mergeOnAnIdGivenWithD()
	{
		String out = run("data", "-config", "src", "-item", "incident", "-op", "merge", "-keys", "1", "-D", "1=REQ7", "-D", "short_description=new", "-report");
		assertTrue(out.contains("incident REQ7"), out);
		assertEquals("new", src.records("incident").get("REQ7").get("short_description"), "created with the id of -D 1");
		assertFalse(src.records("incident").get("REQ7").containsKey("1"), "the id is not written as a value");

		run("data", "-config", "src", "-item", "incident", "-op", "merge", "-keys", "1", "-D", "1=REQ7", "-D", "short_description=changed");
		assertEquals(6, src.records("incident").size(), "same id: updated, not created again");
		assertEquals("changed", src.records("incident").get("REQ7").get("short_description"));

		run("data", "-config", "src", "-item", "incident", "-op", "merge", "-keys", "$id", "-D", "$id=REQ8", "-D", "state=1");
		assertEquals("1", src.records("incident").get("REQ8").get("state"), "-D $id with -keys $id");

		run("data", "-config", "src", "-item", "incident", "-op", "update", "-id", "0001", "-D", "$id=0001", "-D", "state=7");
		assertEquals("7", src.records("incident").get("0001").get("state"), "the same id on an existing record");

		RuntimeException changed = assertThrows(RuntimeException.class,
				() -> run("data", "-config", "src", "-item", "incident", "-op", "update", "-id", "0001", "-D", "1=0009", "-D", "state=8"));
		assertTrue(changed.getMessage().contains("cannot be changed"), changed.getMessage());
		assertEquals("7", src.records("incident").get("0001").get("state"), "not written");

		RuntimeException create = assertThrows(RuntimeException.class,
				() -> run("data", "-config", "src", "-item", "incident", "-op", "create", "-D", "1=REQ9", "-D", "state=1"));
		assertTrue(create.getMessage().contains("kept only by -op merge -keys 1"), create.getMessage());

		RuntimeException otherKeys = assertThrows(RuntimeException.class,
				() -> run("data", "-config", "src", "-item", "incident", "-op", "merge", "-keys", "number", "-D", "number=INC9", "-D", "$id=REQ9"));
		assertTrue(otherKeys.getMessage().contains("kept only by -op merge -keys $id"), otherKeys.getMessage());
		assertEquals(7, src.records("incident").size(), "nothing created by the refused operations");
	}

	@Test
	void attachmentsAreCopiedAndMapped()
	{
		String source = src.records("incident").keySet().iterator().next();
		src.attach("incident", source, "Att 1", "a.txt");
		src.attach("incident", source, "Att 2", "b.txt");

		String[] migrate = {"data", "-config", "dst", "-item", "incident", "-source", "src", "-Q", "number=INC1", "-match.q", "correlation_id=${S.number}", "-op", "merge",
				"-D", "correlation_id=${S.number}", "-attachments.map", "Att 1=Log 3"};
		run(migrate);
		String target = dst.records("incident").keySet().iterator().next();
		assertEquals(Map.of("Log 3", "a.txt", "Att 2", "b.txt"), dst.attachments("incident", target), "mapped field, else the same field");
		assertEquals(2, dst.uploads);

		run(migrate);
		assertEquals(1, dst.records("incident").size(), "found again by correlation_id");
		assertEquals(2, dst.uploads, "same files in the same fields: not sent again");

		src.attach("incident", source, "Att 2", "c.txt");
		run(migrate);
		assertEquals("c.txt", dst.attachments("incident", target).get("Att 2"), "a changed file is sent again");
		assertEquals(3, dst.uploads);

		// a target without attachment fields (ServiceNow): the same file under another name is not added again
		dst.attach("incident", target, "attachment:x1", "d.txt");
		src.attach("incident", source, "Att 3", "d.txt");
		run(migrate);
		assertEquals(3, dst.uploads, "d.txt is already there");

		RuntimeException e = assertThrows(RuntimeException.class, () -> run("data", "-config", "dst", "-item", "incident", "-source", "src", "-op", "merge",
				"-match", "number", "-attachments.map", "Att 1"));
		assertTrue(e.getMessage().contains("source=target"), e.getMessage());
	}

	@Test
	void excludedAttributesAreNotCopied()
	{
		src.records("incident").values().iterator().next().put("group", "Service Desk");
		run("data", "-config", "dst", "-item", "incident", "-source", "src", "-Q", "number=INC1", "-match.q", "correlation_id=${S.short_description}",
				"-op", "merge", "-DD", "short_description, state", "-D", "state=${S.state}9", "-D", "correlation_id=${S.short_description}");
		Map<String, Object> record = dst.records("incident").values().iterator().next();
		assertEquals("Service Desk", record.get("group"), "copied");
		assertNull(record.get("short_description"), "excluded: not copied");
		assertEquals("19", record.get("state"), "excluded, but a -D of it wins");
		assertEquals("item 1", record.get("correlation_id"), "an excluded attribute is still S.attr");
	}

	@Test
	void mergedRecordsKeepTheSystemValuesOfTheSource()
	{
		run("data", "-config", "dst", "-item", "incident", "-source", "src", "-Q", "number=INC1", "-op", "merge", "-keys", "correlation_id",
				"-D", "correlation_id=${S.short_description}");
		assertEquals("test", dst.mergedBy, "creator of the source record");
		assertEquals(java.time.Instant.EPOCH, dst.mergedOn, "creation time of the source record");

		run("data", "-config", "dst", "-item", "incident", "-source", "src", "-Q", "number=INC1", "-op", "merge", "-keys", "correlation_id",
				"-D", "correlation_id=${S.short_description}x", "-DD", "$createdBy");
		assertNull(dst.mergedBy, "-DD $createdBy: left out");
		assertEquals(java.time.Instant.EPOCH, dst.mergedOn);
	}

	@Test
	void attachmentDownloadedIntoAFolder() throws IOException
	{
		String id = src.records("incident").keySet().iterator().next();
		src.attach("incident", id, "Att 1", "a.txt");
		Files.createDirectories(dir.resolve("existing"));

		run("attachment", "incident", id, "-config", "src", "-get", "a.txt", "-file", "existing");
		assertTrue(Files.isRegularFile(dir.resolve("existing/a.txt")), "an existing folder: the file goes in it");
		run("attachment", "incident", id, "-config", "src", "-get", "a.txt", "-file", "new/");
		assertTrue(Files.isRegularFile(dir.resolve("new/a.txt")), "a trailing separator: a new folder");
		run("attachment", "incident", id, "-config", "src", "-get", "a.txt", "-file", "sub/b.txt");
		assertTrue(Files.isRegularFile(dir.resolve("sub/b.txt")), "a file name: the folder is created");
	}

	@Test
	void qualificationMarkersAsInAREasy()
	{
		ShellContext context = new ShellContext(shell, MemoryConnector::get, () -> Arrays.asList("src", "dst"), new PrintStream(bytes, true), dir)
				.with("F", Map.of("A", "Laptop \"15\"", "B", "x|y"));
		assertEquals("'200000003' = \"Laptop \"\"15\"\"\" AND '200000004' = \"x|y\" AND '7' = 1",
				org.smeasy.shell.actions.ActionUtility.qualification("|200000003| = ||${A}|| AND |200000004| = ||${B}|| AND |7| = 1", context),
				"quotes doubled, a | of a value is not a marker");
		assertEquals("state=1", org.smeasy.shell.actions.ActionUtility.qualification("state=1", context), "no marker: unchanged");
		assertEquals("'a' = \"true\"", org.smeasy.shell.actions.ActionUtility.qualification("|a| = ||${= false || true}||", context), "|| inside a JEXL template");
		assertThrows(ShellException.class, () -> org.smeasy.shell.actions.ActionUtility.qualification("|a = 1", context));
	}

	@Test
	void namedLookupOnceForSeveralValues()
	{
		dst.put("incident", "number", "INC1", "short_description", "target", "correlation_id", "C-1");
		int before = dst.searches;
		run("data", "-config", "src", "-item", "incident", "-op", "update", "-Q", "number=INC2",
				"-lookup.ref.config", "dst", "-lookup.ref.item", "incident", "-lookup.ref.q", "correlation_id=C-1",
				"-D", "group=${ref.$id}", "-D", "short_description=${ref.short_description} ${ref.number}");
		assertEquals(1, dst.searches - before, "one search for two values");
		Map<String, Object> updated = null;
		for (Map<String, Object> record : src.records("incident").values())
		{
			if ("INC2".equals(record.get("number"))) updated = record;
		}
		assertEquals(dst.records("incident").keySet().iterator().next(), updated.get("group"));
		assertEquals("target INC1", updated.get("short_description"));

		RuntimeException e = assertThrows(RuntimeException.class, () -> run("data", "-config", "src", "-item", "incident", "-op", "update", "-Q", "number=INC2",
				"-lookup.ref.config", "dst", "-lookup.ref.item", "incident", "-lookup.ref.q", "correlation_id=none", "-lookup.ref.required", "-D", "group=${ref.$id}"));
		assertTrue(e.getMessage().contains("nothing found"), e.getMessage());

		before = dst.searches;
		run("data", "-config", "src", "-item", "incident", "-op", "update", "-Q", "number=INC4",
				"-lookup.ref.config", "dst", "-lookup.ref.item", "incident", "-lookup.ref.q", "correlation_id=C-1", "-lookup.ref.when", "S['group'] != null && S['group'] != ''",
				"-D", "short_description=${ref.$id}x");
		assertEquals(0, dst.searches - before, "condition false: no search");
		boolean found = false;
		for (Map<String, Object> record : src.records("incident").values())
		{
			if ("INC4".equals(record.get("number"))) found = "x".equals(record.get("short_description"));
		}
		assertTrue(found, "the lookup values are empty");

		ShellContext context = new ShellContext(shell, MemoryConnector::get, () -> Arrays.asList("src", "dst"), new PrintStream(bytes, true), dir);
		ShellOptions options = new ShellOptions();
		options.set("lookup.ref.config", "dst");
		options.set("lookup.ref.item", "incident");
		options.set("lookup.ref.q", "correlation_id=C-1");
		options.set("lookup.ref.cache", "true");
		before = dst.searches;
		for (int i = 0; i < 3; i++)
		{
			ShellContext scope = org.smeasy.shell.actions.ActionUtility.lookups(options, context.with("row", i), false);
			assertEquals("C-1", scope.text("${ref.correlation_id}"));
		}
		assertEquals(1, dst.searches - before, "the same query once per command");

		// cache of 2 results: the least recently used one is dropped
		dst.put("incident", "number", "INC2", "correlation_id", "C-2");
		dst.put("incident", "number", "INC3", "correlation_id", "C-3");
		ShellContext small = new ShellContext(shell, MemoryConnector::get, () -> Arrays.asList("src", "dst"), new PrintStream(bytes, true), dir);
		options.set("lookup.cache.size", "2");
		before = dst.searches;
		for (String value : new String[]{"C-1", "C-2", "C-1", "C-3", "C-1", "C-2"})
		{
			options.set("lookup.ref.q", "correlation_id=" + value);
			assertEquals(value, org.smeasy.shell.actions.ActionUtility.lookups(options, small, false).text("${ref.correlation_id}"));
		}
		assertEquals(4, dst.searches - before, "C-1, C-2, C-3 searched, C-1 kept (recently used), C-2 dropped by C-3 and searched again");

		// a lookup using another one, given before it: the name read first, then the record of that name
		ShellOptions chain = new ShellOptions();
		chain.set("lookup.tgt.config", "dst");
		chain.set("lookup.tgt.item", "incident");
		chain.set("lookup.tgt.q", "correlation_id=${src.correlation_id}");
		chain.set("lookup.tgt.when", "src.correlation_id != null");
		chain.set("lookup.src.config", "dst");
		chain.set("lookup.src.item", "incident");
		chain.set("lookup.src.q", "number=${S.number}");
		ShellContext row = context.withRecord("S", dst.search(org.smeasy.core.api.query.ItemQuery.nativeQuery("incident", "number=INC3")).items().get(0));
		assertEquals("INC3", org.smeasy.shell.actions.ActionUtility.lookups(chain, row, true).text("${tgt.number}"), "src, then tgt; both for every record");
		String once = org.smeasy.shell.actions.ActionUtility.lookups(chain, row, false).text("${tgt.number}");
		assertTrue(once == null || once.isEmpty(), "nothing done once per command: " + once);

		chain.set("lookup.src.q", "number=${tgt.number}");
		assertThrows(ShellException.class, () -> org.smeasy.shell.actions.ActionUtility.lookups(chain, row, true), "using each other");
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
		assertTrue(out.contains("[job] Job job: data") && out.contains("Job job done: "), out);
		assertEquals("from-job", src.records("incident").get("0002").get("group"));
		assertNull(src.records("incident").get("0004").get("group"), "-limit given on the command line");
	}

	@Test
	void severalJobsInOneFile() throws IOException
	{
		Files.createDirectories(dir.resolve("jobs"));
		Files.writeString(dir.resolve("jobs/batch.properties"), "# Several jobs\njobs = set-2, set-1, count\n"
				+ "action = data\nconfig = src\nitem = incident\nop = update\n"
				+ "set-2.description = group of the state 2\nset-2.Q.state = 2\nset-2.D.group = g2\n"
				+ "set-1.Q.state = 1\nset-1.D.group = g1\n"
				+ "count.action = count\n");

		String all = run("run", "batch");
		assertTrue(all.indexOf("Job batch:set-2: data") < all.indexOf("Job batch:set-1: data")
				&& all.indexOf("Job batch:set-1: data") < all.indexOf("Job batch:count: count"), "in the order of 'jobs': " + all);
		assertEquals("g2", src.records("incident").get("0002").get("group"));
		assertEquals("g1", src.records("incident").get("0001").get("group"));

		String one = run("run", "batch:set-*", "-D", "group=cli");
		assertTrue(one.contains("set-2") && one.contains("set-1") && !one.contains(":count"), one);
		assertEquals("cli", src.records("incident").get("0001").get("group"), "command line overrides");

		String list = run("run");
		assertTrue(list.contains("batch:set-2") && list.contains("group of the state 2") && list.contains("batch:count"), list);

		assertThrows(ShellException.class, () -> run("run", "batch:nope"));

		// at the same time: every line of a job prefixed, all done
		String parallel = run("run", "batch:set-*", "-parallel", "-D", "group=par");
		assertTrue(parallel.contains("Running 2 jobs in parallel (2 at a time)") && parallel.contains("[batch:set-1] Job batch:set-1 done")
				&& parallel.contains("[batch:set-2] Job batch:set-2 done"), parallel);
		assertEquals("par", src.records("incident").get("0001").get("group"));
		assertEquals("par", src.records("incident").get("0002").get("group"));
		for (String line : parallel.split("\\R"))
		{
			if (line.startsWith("batch:") || line.isEmpty()) fail("a line without its job: " + line);
		}
		Files.writeString(dir.resolve("jobs/bad.properties"), "jobs = D\naction = count\n");
		assertThrows(ShellException.class, () -> run("run", "bad"), "an option prefix is not a job name");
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
		assertTrue(out.contains("[broken] Step broken failed: ") && out.contains("[again] Step ") && out.contains(" skipped (when is false)")
				&& out.contains("[report] Step report done: "), "the lines of every step start with [step]: " + out);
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
