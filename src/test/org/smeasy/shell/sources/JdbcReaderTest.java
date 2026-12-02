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
import org.smeasy.shell.ShellException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link JdbcReader} on an in-memory H2 database (test library of libs/tools).
 */
class JdbcReaderTest
{
	private static final String URL = "jdbc:h2:mem:jdbcreader;DB_CLOSE_DELAY=-1";

	@TempDir
	Path dir;

	private Connection keeper;

	@BeforeEach
	void setUp() throws SQLException
	{
		keeper = DriverManager.getConnection(URL, "sa", "");
		try (Statement statement = keeper.createStatement())
		{
			statement.execute("DROP TABLE IF EXISTS CDC_USERS");
			statement.execute("CREATE TABLE CDC_USERS (SEQ BIGINT, OP_TYPE CHAR(1), LOGIN VARCHAR(40), SALARY DECIMAL(10,2), HIRED DATE, "
					+ "CHANGED TIMESTAMP, ACTIVE BOOLEAN, NOTE VARCHAR(100))");
			for (int i = 1; i <= 5; i++)
			{
				statement.execute("INSERT INTO CDC_USERS VALUES (" + i + ", '" + (i == 5 ? "D" : "I") + "', 'user" + i + "', " + (1000 + i) + ".50, DATE '2024-03-0" + i
						+ "', TIMESTAMP '2024-03-0" + i + " 10:00:00', " + (i % 2 == 0) + ", " + (i == 3 ? "NULL" : "'it''s :not a parameter'") + ")");
			}
		}
	}

	@AfterEach
	void tearDown() throws SQLException
	{
		keeper.close();
	}

	private Map<String, String> definition()
	{
		Map<String, String> definition = new LinkedHashMap<>();
		definition.put("name", "testdb");
		definition.put("type", "jdbc");
		definition.put("url", URL);
		definition.put("username", "sa");
		definition.put("password", "");
		definition.put("timezone", "Europe/Bucharest");
		return definition;
	}

	private static List<List<String>> all(SourceReader reader) throws IOException
	{
		List<List<String>> rows = new ArrayList<>();
		for (List<String> row = reader.next(); row != null; row = reader.next()) rows.add(row);
		return rows;
	}

	@Test
	void namedParameters()
	{
		List<String> names = new ArrayList<>();
		String sql = JdbcReader.parse("SELECT a::text, ':x' AS q, \"b:c\" FROM t -- :comment\nWHERE s > :seq AND d = :day /* :no */", names);

		assertEquals(Arrays.asList("seq", "day"), names);
		assertEquals("SELECT a::text, ':x' AS q, \"b:c\" FROM t -- :comment\nWHERE s > ? AND d = ? /* :no */", sql);
		assertEquals("SELECT * FROM HR.USERS WHERE A = 1", JdbcReader.query("HR.USERS", "A = 1"));
		assertThrows(ShellException.class, () -> JdbcReader.query("USERS; DROP TABLE X", null));
	}

	@Test
	void valuesAsTexts() throws IOException
	{
		try (JdbcReader reader = new JdbcReader(definition(), "SELECT * FROM CDC_USERS ORDER BY SEQ", null, null, 0, 0))
		{
			assertEquals(Arrays.asList("SEQ", "OP_TYPE", "LOGIN", "SALARY", "HIRED", "CHANGED", "ACTIVE", "NOTE"), reader.header());

			List<List<String>> rows = all(reader);
			assertEquals(5, rows.size());
			// 10:00 in Bucharest (UTC+2 in March) is 08:00 UTC
			assertEquals(Arrays.asList("1", "I", "user1", "1001.5", "2024-03-01", "2024-03-01 08:00:00", "false", "it's :not a parameter"), rows.get(0));
			assertNull(rows.get(2).get(7));
			assertEquals(5, reader.row());
		}
	}

	@Test
	void variablesAndLimit() throws IOException
	{
		Map<String, Object> variables = Collections.<String, Object>singletonMap("op", "I");
		try (JdbcReader reader = new JdbcReader(definition(), "SELECT LOGIN FROM CDC_USERS WHERE OP_TYPE = :op ORDER BY SEQ", variables::get, null, 0, 2))
		{
			assertEquals(Arrays.asList(Collections.singletonList("user1"), Collections.singletonList("user2")), all(reader));
		}

		try (JdbcReader reader = new JdbcReader(definition(), "SELECT * FROM CDC_USERS WHERE LOGIN = :who", name -> null, null, 0, 0))
		{
			assertThrows(ShellException.class, reader::next);
		}
	}

	@Test
	void stateGoesOnAfterTheLastCommit() throws IOException, SQLException
	{
		Path file = dir.resolve("state/users.properties");
		JdbcReader.State state = new JdbcReader.State(file, "SEQ", "0");
		String sql = "SELECT SEQ, LOGIN FROM CDC_USERS WHERE SEQ > :seq ORDER BY SEQ";

		try (JdbcReader reader = new JdbcReader(definition(), sql, null, state, 0, 0))
		{
			reader.next();
			reader.next();
			reader.commit();
			reader.next();
			// not committed: read again by the next run (at-least-once)
		}
		assertTrue(new String(Files.readAllBytes(file), StandardCharsets.UTF_8).contains("SEQ=2"));

		try (JdbcReader reader = new JdbcReader(definition(), sql, null, state, 0, 0))
		{
			List<List<String>> rows = all(reader);
			assertEquals("3", rows.get(0).get(0));
			assertEquals(3, rows.size());
			reader.commit();
		}

		try (Statement statement = keeper.createStatement())
		{
			statement.execute("INSERT INTO CDC_USERS (SEQ, OP_TYPE, LOGIN) VALUES (6, 'U', 'user6')");
		}
		try (JdbcReader reader = new JdbcReader(definition(), sql, null, state, 0, 0))
		{
			assertEquals(Collections.singletonList(Arrays.asList("6", "user6")), all(reader));
		}
	}

	@Test
	void timestampStateAndWindows() throws IOException
	{
		Path file = dir.resolve("changed.properties");
		JdbcReader.State state = new JdbcReader.State(file, "CHANGED", "1970-01-01 00:00:00");
		String sql = "SELECT LOGIN, CHANGED FROM CDC_USERS WHERE CHANGED > :changed ORDER BY CHANGED";

		try (JdbcReader reader = new JdbcReader(definition(), sql, null, state, 2, 0))
		{
			List<List<String>> rows = all(reader);
			assertEquals(5, rows.size(), "three executions of two rows");
			assertEquals("user5", rows.get(4).get(0));
			reader.commit();
			// the position is kept in the zone of the source, as it is bound again
			assertEquals("2024-03-05 10:00:00.0", reader.position());
		}

		try (JdbcReader reader = new JdbcReader(definition(), sql, null, state, 2, 0))
		{
			assertNull(reader.next());
		}

		try (JdbcReader reader = new JdbcReader(definition(), "SELECT LOGIN, ACTIVE FROM CDC_USERS WHERE ACTIVE = :active", null,
				new JdbcReader.State(dir.resolve("loop.properties"), "ACTIVE", "true"), 1, 0))
		{
			reader.next();
			assertThrows(ShellException.class, reader::next, "a window that does not advance");
		}
	}

	@Test
	void dataSourceOfTheContainer() throws IOException
	{
		org.h2.jdbcx.JdbcDataSource pool = new org.h2.jdbcx.JdbcDataSource();
		pool.setURL(URL);
		pool.setUser("sa");
		pool.setPassword("");

		Map<String, String> definition = new LinkedHashMap<>();
		definition.put("name", "hr");
		definition.put("type", "jdbc");
		definition.put("datasource", "hr");

		JdbcReader.dataSources(name -> name.equals("hr") ? pool : null);
		try
		{
			try (JdbcReader reader = new JdbcReader(definition, "SELECT LOGIN FROM CDC_USERS ORDER BY SEQ", null, null, 0, 0))
			{
				assertEquals(5, all(reader).size());
			}

			definition.put("datasource", "other");
			assertThrows(ShellException.class, () -> new JdbcReader(definition, "SELECT 1", null, null, 0, 0).next());
		}
		finally
		{
			JdbcReader.dataSources(null);
		}
	}

	@Test
	void errors()
	{
		JdbcReader.State noStart = new JdbcReader.State(dir.resolve("none.properties"), "SEQ", null);
		assertThrows(ShellException.class, () -> new JdbcReader(definition(), "SELECT SEQ FROM CDC_USERS WHERE SEQ > :seq", null, noStart, 0, 0).next());

		JdbcReader.State noColumn = new JdbcReader.State(dir.resolve("none.properties"), "MISSING", "0");
		assertThrows(ShellException.class, () -> new JdbcReader(definition(), "SELECT SEQ FROM CDC_USERS", null, noColumn, 0, 0).next());

		Map<String, String> other = definition();
		other.put("url", "jdbc:nodriver://host/db");
		other.put("driver.path", dir.toString());
		IOException e = assertThrows(IOException.class, () -> new JdbcReader(other, "SELECT 1", null, null, 0, 0).next());
		assertTrue(e.getMessage().contains("No JDBC driver for jdbc:nodriver"), e.getMessage());
	}
}
