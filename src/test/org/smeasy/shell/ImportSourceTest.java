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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * <code>import -source</code>: rows of a database (in-memory H2) loaded into an in-memory connector, with a state.
 */
class ImportSourceTest
{
	private static final String URL = "jdbc:h2:mem:importsource;DB_CLOSE_DELAY=-1";

	@TempDir
	Path dir;

	private final Shell shell = new Shell();
	private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
	private Connection keeper;
	private MemoryConnector dst;

	@BeforeEach
	void setUp() throws SQLException
	{
		dst = MemoryConnector.reset("dst").define("sys_user", "user_name!", "email", "active");
		keeper = DriverManager.getConnection(URL, "sa", "");
		try (Statement statement = keeper.createStatement())
		{
			statement.execute("DROP TABLE IF EXISTS CDC_USERS");
			statement.execute("CREATE TABLE CDC_USERS (SEQ BIGINT, OP_TYPE CHAR(1), LOGIN VARCHAR(40), EMAIL VARCHAR(80))");
			statement.execute("INSERT INTO CDC_USERS VALUES (1, 'I', 'jdoe', 'JDoe@Corp.com'), (2, 'I', 'asmith', 'asmith@corp.com'), "
					+ "(3, 'U', 'jdoe', 'john.doe@corp.com'), (4, 'D', 'asmith', NULL)");
		}
	}

	@AfterEach
	void tearDown() throws SQLException
	{
		keeper.close();
	}

	private String run(String... tokens)
	{
		Map<String, String> source = new LinkedHashMap<>();
		source.put("name", "hrdb");
		source.put("type", "jdbc");
		source.put("url", URL);
		source.put("username", "sa");
		source.put("password", "");
		source.put("state.path", dir.resolve("state").toString());

		bytes.reset();
		ShellContext context = new ShellContext(shell, MemoryConnector::get, () -> Collections.singletonList("dst"),
				name -> name.equals("hrdb") ? source : null, () -> Collections.singletonList("hrdb"), new PrintStream(bytes, true), dir);
		shell.run(context, Arrays.asList(tokens));
		return bytes.toString(StandardCharsets.UTF_8);
	}

	private String[] sync(String... extra)
	{
		String[] base = {"import", "-source", "hrdb", "-sql", "SELECT * FROM CDC_USERS WHERE SEQ > :seq ORDER BY SEQ", "-state", "users",
				"-state.column", "SEQ", "-state.start", "0", "-batch", "2", "-call", "data", "-config", "dst", "-item", "sys_user", "-op", "merge",
				"-match", "user_name", "-D", "user_name=${F.LOGIN}", "-D", "email=${F.EMAIL}", "-D", "active=${= F.OP_TYPE != 'D'}"};
		String[] all = Arrays.copyOf(base, base.length + extra.length);
		System.arraycopy(extra, 0, all, base.length, extra.length);
		return all;
	}

	private Map<String, Object> user(String login)
	{
		for (Map<String, Object> record : dst.records("sys_user").values())
		{
			if (login.equals(record.get("user_name"))) return record;
		}
		return null;
	}

	@Test
	void changeTableIntoTheConnector() throws Exception
	{
		String out = run(sync());
		assertTrue(out.contains("import: 4 record(s) read"), out);
		assertEquals(2, dst.records("sys_user").size());
		assertEquals("john.doe@corp.com", user("jdoe").get("email"));
		assertEquals("false", String.valueOf(user("asmith").get("active")));

		Path state = dir.resolve("state/users.properties");
		assertTrue(new String(Files.readAllBytes(state), StandardCharsets.UTF_8).contains("SEQ=4"));

		// next run: only the new changes
		try (Statement statement = keeper.createStatement())
		{
			statement.execute("INSERT INTO CDC_USERS VALUES (5, 'I', 'bwhite', 'bwhite@corp.com')");
		}
		out = run(sync());
		assertTrue(out.contains("import: 1 record(s) read"), out);
		assertEquals(3, dst.records("sys_user").size());

		assertTrue(run("list").contains("hrdb"), "list shows the sources");
	}

	@Test
	void operationFromTheRowCacheAndUnchangedValues()
	{
		// the operation comes from the row: a delete in the source deletes the target record
		String out = run("import", "-source", "hrdb", "-sql", "SELECT * FROM CDC_USERS ORDER BY SEQ", "-call", "data", "-config", "dst",
				"-item", "sys_user", "-op", "${= F.OP_TYPE == 'D' ? 'delete' : 'merge'}", "-match", "user_name", "-match.cache",
				"-D", "user_name=${F.LOGIN}", "-D", "email=${F.EMAIL}", "-report");
		assertTrue(out.contains("deleted sys_user"), out);
		assertEquals(1, dst.records("sys_user").size());
		assertEquals("john.doe@corp.com", user("jdoe").get("email"));
		assertEquals(0, dst.searches, "-match.cache: no search per row");

		// the same rows again: nothing changed, nothing written
		dst.updates = 0;
		run("import", "-source", "hrdb", "-table", "CDC_USERS", "-where", "SEQ = 3", "-call", "data", "-config", "dst", "-item", "sys_user",
				"-op", "merge", "-match", "user_name", "-D", "user_name=${F.LOGIN}", "-D", "email=${F.EMAIL}");
		assertEquals(0, dst.updates, "unchanged values are not sent");

		// inserts skipped (asmith, deleted above, is not created again), the update of jdoe changes nothing
		out = run("import", "-source", "hrdb", "-table", "CDC_USERS", "-where", "OP_TYPE <> 'D'", "-call", "data", "-config", "dst", "-item", "sys_user",
				"-op", "${= F.OP_TYPE == 'I' ? 'skip' : 'merge'}", "-match", "user_name", "-D", "user_name=${F.LOGIN}", "-report");
		assertFalse(out.contains("created"), out);
	}

	@Test
	void errorsOfEveryRowInOneFile() throws Exception
	{
		for (String login : new String[]{"jdoe", "jdoe", "asmith", "asmith"}) dst.put("sys_user", "user_name", login);
		Files.write(dir.resolve("errors.txt"), "old content\n".getBytes(StandardCharsets.UTF_8));

		run("import", "-source", "hrdb", "-table", "CDC_USERS", "-call", "data", "-config", "dst", "-item", "sys_user", "-op", "merge",
				"-match", "user_name", "-D", "user_name=${F.LOGIN}", "-force", "-errorsout", "errors.txt");

		List<String> lines = Files.readAllLines(dir.resolve("errors.txt"), StandardCharsets.UTF_8);
		assertEquals(4, lines.size(), "one line per failed row, the old content removed: " + lines);
		assertTrue(lines.get(0).contains("More than one"), lines.get(0));
	}

	@Test
	void tableAndErrors()
	{
		String out = run("import", "-source", "hrdb", "-table", "CDC_USERS", "-where", "OP_TYPE = 'I'", "-call", "data", "-config", "dst",
				"-item", "sys_user", "-op", "merge", "-match", "user_name", "-D", "user_name=${F.LOGIN}");
		assertTrue(out.contains("import: 2 record(s) read"), out);

		assertThrows(ShellException.class, () -> run("import", "-source", "nope", "-table", "CDC_USERS", "-call", "data"));
		assertThrows(ShellException.class, () -> run("import", "-source", "hrdb", "-call", "data"), "no -sql / -table");
		assertThrows(ShellException.class, () -> run("import", "-source", "hrdb", "-table", "CDC_USERS", "-state", "x", "-call", "data"), "no -state.column");
	}
}
