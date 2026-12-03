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

import org.smeasy.shell.ShellException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.math.BigDecimal;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.ServiceLoader;
import java.util.function.Function;
import java.util.regex.Pattern;

import javax.sql.DataSource;

/**
 * Rows of an SQL query on a JDBC source (<code>type = jdbc</code>), read without an intermediate file.
 * <p>
 * The source is defined by a properties file (<code>conf/&lt;name&gt;.properties</code> on the command line):
 * <ul>
 * 	<li><code>url</code> (required), <code>username</code>, <code>password</code>; <code>property.&lt;key&gt;</code>
 * 	are passed to the driver;</li>
 * 	<li><code>driver</code>: class of a driver that does not register itself (old drivers only);
 * 	<code>driver.path</code>: folder of driver jars (default <code>libs/jdbc</code> of the SMEasy home), used when no
 * 	driver of the class path accepts the URL;</li>
 * 	<li><code>fetch.size</code> (default 1000), <code>timeout</code> (query timeout in seconds, default none),
 * 	<code>read.only</code> (default <code>true</code>), <code>timezone</code> (zone of the dates without zone, default
 * 	the zone of the JVM).</li>
 * </ul>
 * Query parameters are named, <code>:name</code>, and bound (never concatenated): the state column gives the
 * position of the last committed run, the other names are variables of the shell.
 * <p>
 * Values are texts for the connectors: timestamps converted to UTC as <code>yyyy-MM-dd HH:mm:ss</code> (the internal
 * format of ServiceNow), dates as <code>yyyy-MM-dd</code>, numbers without exponent or trailing zeros, binary values
 * in Base64; the "zero dates" of MySQL / MariaDB (<code>0000-00-00</code>) are no value.
 * <p>
 * <b>Data sources of a container.</b> In Karaf the definition has no <code>url</code> but a <code>datasource</code>
 * key: the name of a <code>javax.sql.DataSource</code> service (pax-jdbc), found by the lookup set with
 * {@link #dataSources(Function)}; the pool of the container gives the connections.
 * <p>
 * <b>State.</b> With a {@link State}, the reader remembers the value of the state column of the last row returned
 * and {@link #commit()} writes it in the state file (atomically). The next run binds it to <code>:column</code>
 * (case-insensitive), e.g. <code>WHERE SEQ &gt; :seq ORDER BY SEQ</code>. With a window the query is run again from
 * the last position each time a window of rows is read, so that no cursor stays open for hours.
 */
public final class JdbcReader implements SourceReader
{
	private static final Logger log = LoggerFactory.getLogger(JdbcReader.class);

	/** Type of a JDBC source in its definition file */
	public static final String TYPE = "jdbc";

	private static final DateTimeFormatter UTC_TEXT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
	private static final Pattern INTEGER = Pattern.compile("-?\\d+");
	private static final Pattern DECIMAL = Pattern.compile("-?\\d*\\.\\d+");
	private static final Pattern TIMESTAMP = Pattern.compile("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}(\\.\\d+)?");
	private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

	/**
	 * Position kept between runs.
	 *
	 * @param file   state file (a properties file, created when first committed)
	 * @param column column giving the position (e.g. a sequence or a modification date), bound as <code>:column</code>
	 * @param start  position of the first run, when the file has none yet; <code>null</code> to require the file
	 */
	public record State(Path file, String column, String start)
	{
        //no content here
	}

	private static volatile Function<String, DataSource> dataSources;

	private final Map<String, String> definition;
	private final String sql;
	private final List<String> parameters = new ArrayList<>();
	private final Function<String, Object> variables;
	private final State state;
	private final int window;
	private final int limit;
	private final ZoneId zone;

	private URLClassLoader loader;
	private Connection connection;
	private boolean pooled;
	private PreparedStatement statement;
	private ResultSet rows;
	private int[] types;
	private List<String> header;
	private int stateIndex = -1;
	private String position;
	private String committed;
	private String windowStart;
	private int inWindow;
	private int returned;

	/**
	 * Create the reader; the connection is opened on first use.
	 *
	 * @param definition source definition (resolved values: no secret references)
	 * @param sql        query, with named parameters <code>:name</code>
	 * @param variables  value of a named parameter that is not the state column, <code>null</code> if unknown
	 * @param state      position kept between runs, <code>null</code> for none
	 * @param window     rows per execution of the query (needs a state), 0 for one execution
	 * @param limit      maximum rows to return, 0 for all
	 */
	public JdbcReader(Map<String, String> definition, String sql, Function<String, Object> variables, State state, int window, int limit)
	{
		this.definition = definition;
		this.sql = parse(sql, parameters);
		this.variables = variables;
		this.state = state;
		this.window = state != null ? Math.max(window, 0) : 0;
		this.limit = Math.max(limit, 0);

		String timezone = definition.get("timezone");

		this.zone = timezone != null && !timezone.trim().isEmpty() ? ZoneId.of(timezone.trim()) : ZoneId.systemDefault();
	}

	/**
	 * Set how the data sources of the container are found (Karaf: the <code>DataSource</code> services, by name).
	 *
	 * @param lookup gives a data source by name, <code>null</code> if unknown; <code>null</code> to remove the lookup
	 */
	public static void dataSources(Function<String, DataSource> lookup)
	{
		dataSources = lookup;
	}

	/**
	 * Build the query of a table: <code>SELECT * FROM table [WHERE where]</code>.
	 *
	 * @param table table (may be qualified, e.g. <code>HR.EMPLOYEES</code>)
	 * @param where condition, <code>null</code> for none
	 * @return query
	 */
	public static String query(String table, String where)
	{
		if (!table.matches("[A-Za-z0-9_$#.\"]+")) throw new ShellException("Invalid table name '" + table + "'");

        return "SELECT * FROM " + table + (where != null && !where.trim().isEmpty() ? " WHERE " + where : "");
	}

	/**
	 * Replace the named parameters <code>:name</code> of a query by <code>?</code>, outside quotes and comments.
	 * <code>::</code> (PostgreSQL casts) is kept.
	 *
	 * @param sql   query
	 * @param names receives the parameter names, in order
	 * @return JDBC query
	 */
	static String parse(String sql, List<String> names)
	{
		StringBuilder out = new StringBuilder(sql.length());
		int i = 0;

		while (i < sql.length())
		{
			char c = sql.charAt(i);

			if (c == '\'' || c == '"')
			{
				int end = sql.indexOf(c, i + 1);
				while (end > 0 && end + 1 < sql.length() && sql.charAt(end + 1) == c) end = sql.indexOf(c, end + 2);
				end = end < 0 ? sql.length() : end + 1;
				out.append(sql, i, end);
				i = end;
			}
			else if (c == '-' && i + 1 < sql.length() && sql.charAt(i + 1) == '-')
			{
				int end = sql.indexOf('\n', i);
				end = end < 0 ? sql.length() : end;
				out.append(sql, i, end);
				i = end;
			}
			else if (c == '/' && i + 1 < sql.length() && sql.charAt(i + 1) == '*')
			{
				int end = sql.indexOf("*/", i + 2);
				end = end < 0 ? sql.length() : end + 2;
				out.append(sql, i, end);
				i = end;
			}
			else if (c == ':' && i + 1 < sql.length() && sql.charAt(i + 1) == ':')
			{
				out.append("::");
				i += 2;
			}
			else if (c == ':' && i + 1 < sql.length() && Character.isLetter(sql.charAt(i + 1)))
			{
				int end = i + 1;
				while (end < sql.length() && (Character.isLetterOrDigit(sql.charAt(end)) || sql.charAt(end) == '_')) end++;
				names.add(sql.substring(i + 1, end));
				out.append('?');
				i = end;
			}
			else
			{
				out.append(c);
				i++;
			}
		}

		return out.toString();
	}

	@Override
	public List<String> header() throws IOException
	{
		start();

		return header;
	}

	@Override
	public List<String> next() throws IOException
	{
		start();

		if (limit > 0 && returned >= limit) return null;

		try
		{
			while (!rows.next())
			{
				// a full window: read the next one from the last position
				if (window <= 0 || inWindow < window) return null;
				if (position == null || position.equals(windowStart))
				{
					throw new ShellException("The window does not advance on " + state.column() + ": the query must select " + state.column()
							+ " > :" + state.column() + " ORDER BY " + state.column());
				}

				execute();
			}

			List<String> cells = new ArrayList<>(types.length);
			for (int i = 0; i < types.length; i++) cells.add(text(i + 1, types[i]));

			if (stateIndex >= 0) position = stateText(stateIndex + 1, types[stateIndex]);

			inWindow++;
			returned++;

			return cells;
		}
		catch (SQLException e)
		{
			throw new IOException(name() + ": " + e.getMessage(), e);
		}
	}

	@Override
	public int row()
	{
		return returned;
	}

	/**
	 * Get the position of the last row returned (value of the state column).
	 *
	 * @return position, <code>null</code> without state or before the first row
	 */
	public String position()
	{
		return position;
	}

	@Override
	public void commit() throws IOException
	{
		if (state == null || position == null || position.equals(committed)) return;

		Properties properties = new Properties();
		properties.setProperty(state.column(), position);
		properties.setProperty("updated", OffsetDateTime.now(ZoneOffset.UTC).format(UTC_TEXT) + " UTC");

		Path file = state.file().toAbsolutePath();
		if (file.getParent() != null) Files.createDirectories(file.getParent());

		Path temp = file.resolveSibling(file.getFileName() + ".tmp");
		try (Writer out = Files.newBufferedWriter(temp, StandardCharsets.UTF_8))
		{
			properties.store(out, "SMEasy import state: position of the last processed row");
		}

		try
		{
			Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		}
		catch (AtomicMoveNotSupportedException e)
		{
			Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
		}

		committed = position;
		log.debug("Source {}: position {} = {} saved in {}", name(), state.column(), position, file);
	}

	@Override
	public void close() throws IOException
	{
		try
		{
			closeQuery();

			if (connection != null)
			{
				if (!connection.getAutoCommit()) connection.rollback();
				if (pooled)
				{
					// back to the pool as it was given
					connection.setAutoCommit(true);
					connection.setReadOnly(false);
				}
				connection.close();
			}
		}
		catch (SQLException e)
		{
			throw new IOException(name() + ": " + e.getMessage(), e);
		}
		finally
		{
			connection = null;
			if (loader != null) loader.close();
			loader = null;
		}
	}

	private String name()
	{
		String name = definition.get("name");
		return name != null ? name : definition.get("url");
	}

	private void start() throws IOException
	{
		if (connection != null) return;

		try
		{
			connection = connect();

			if (!"false".equalsIgnoreCase(definition.get("read.only"))) connection.setReadOnly(true);

            // a transaction, so that drivers such as PostgreSQL stream the rows (fetch size)
			connection.setAutoCommit(false);

			if (state != null) position = committed = load();
			execute();

			ResultSetMetaData meta = rows.getMetaData();
			List<String> names = new ArrayList<>();

            types = new int[meta.getColumnCount()];

			for (int i = 0; i < types.length; i++)
			{
				names.add(meta.getColumnLabel(i + 1));
				types[i] = meta.getColumnType(i + 1);
				if (state != null && names.get(i).equalsIgnoreCase(state.column())) stateIndex = i;
			}

			header = Collections.unmodifiableList(names);

			if (state != null && stateIndex < 0) throw new ShellException("The query of " + name() + " has no column " + state.column() + " (state)");
		}
		catch (SQLException e)
		{
			close();
			throw new IOException(name() + ": " + e.getMessage(), e);
		}
		catch (RuntimeException e)
		{
			close();
			throw e;
		}
	}

	private void execute() throws SQLException
	{
		closeQuery();

		statement = connection.prepareStatement(sql, ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY);
		statement.setFetchSize(integer("fetch.size", 1000));

        if (integer("timeout", 0) > 0) statement.setQueryTimeout(integer("timeout", 0));
		if (window > 0) statement.setMaxRows(window);

		for (int i = 0; i < parameters.size(); i++) bind(i + 1, parameters.get(i));

		rows = statement.executeQuery();
		log.debug("Source {}: query run{}", name(), position != null ? " from position " + position : "");
		windowStart = position;
		inWindow = 0;
	}

	private void closeQuery() throws SQLException
	{
		if (rows != null) rows.close();
		if (statement != null) statement.close();

        rows = null;
		statement = null;
	}

	private void bind(int index, String parameter) throws SQLException
	{
		if (state != null && parameter.equalsIgnoreCase(state.column()))
		{
			statement.setObject(index, typed(position));
			return;
		}

		Object value = variables != null ? variables.apply(parameter) : null;
		if (value == null) throw new ShellException("No value for the query parameter: " + parameter);

		statement.setObject(index, value instanceof String ? typed((String) value) : value);
	}

	/**
	 * Get the value to bind for a position or variable text: integer, decimal, timestamp
	 * (<code>yyyy-MM-dd HH:mm:ss[.n]</code>, in the zone of the source), date (<code>yyyy-MM-dd</code>), else text.
	 */
	static Object typed(String text)
	{
		if (text == null) return null;
		if (INTEGER.matcher(text).matches()) return text.length() < 19 ? (Object) Long.valueOf(text) : new BigDecimal(text);
		if (DECIMAL.matcher(text).matches()) return new BigDecimal(text);
		if (TIMESTAMP.matcher(text).matches()) return Timestamp.valueOf(text);
		if (DATE.matcher(text).matches()) return java.sql.Date.valueOf(text);
		return text;
	}

	private String load() throws IOException
	{
		if (Files.isRegularFile(state.file()))
		{
			Properties properties = new Properties();
			try (Reader in = Files.newBufferedReader(state.file(), StandardCharsets.UTF_8))
			{
				properties.load(in);
			}

			String value = properties.getProperty(state.column());
			if (value != null) return value;
		}

		if (state.start() == null)
		{
			throw new ShellException("No position yet in " + state.file() + ": give the first one with -state.start (e.g. 0 or 1970-01-01 00:00:00)");
		}

		return state.start();
	}

	private String text(int column, int type) throws SQLException
	{
		switch (type)
		{
			case Types.TIMESTAMP:
			{
				LocalDateTime value = localDateTime(column);
				return value != null ? value.atZone(zone).withZoneSameInstant(ZoneOffset.UTC).format(UTC_TEXT) : null;
			}
			case Types.TIMESTAMP_WITH_TIMEZONE:
			{
				OffsetDateTime value = rows.getObject(column, OffsetDateTime.class);
				return value != null ? value.atZoneSameInstant(ZoneOffset.UTC).format(UTC_TEXT) : null;
			}
			case Types.DATE:
			{
				LocalDate value = localDate(column);
				return value != null ? value.toString() : null;
			}
			case Types.NUMERIC:
			case Types.DECIMAL:
			case Types.DOUBLE:
			case Types.FLOAT:
			case Types.REAL:
			{
				BigDecimal value = rows.getBigDecimal(column);
				return value != null ? plain(value) : null;
			}
			case Types.BOOLEAN:
			case Types.BIT:
			{
				boolean value = rows.getBoolean(column);
				return rows.wasNull() ? null : String.valueOf(value);
			}
			case Types.BINARY:
			case Types.VARBINARY:
			case Types.LONGVARBINARY:
			case Types.BLOB:
			{
				byte[] value = rows.getBytes(column);
				return value != null ? Base64.getEncoder().encodeToString(value) : null;
			}
			default:
				return rows.getString(column);
		}
	}

	private String stateText(int column, int type) throws SQLException
	{
		if (type == Types.TIMESTAMP)
		{
			// in the zone of the source, as bound again by the next run
			LocalDateTime value = localDateTime(column);
			return value != null ? Timestamp.valueOf(value).toString() : null;
		}

		if (type == Types.DATE)
		{
			LocalDate value = localDate(column);
			return value != null ? value.toString() : null;
		}

		return text(column, type);
	}

	private LocalDateTime localDateTime(int column) throws SQLException
	{
		try
		{
			Timestamp value = rows.getTimestamp(column);
			return value != null ? value.toLocalDateTime() : null;
		}
		catch (SQLException e)
		{
			if (zeroDate(column)) return null;
			throw e;
		}
	}

	private LocalDate localDate(int column) throws SQLException
	{
		try
		{
			java.sql.Date value = rows.getDate(column);
			return value != null ? value.toLocalDate() : null;
		}
		catch (SQLException e)
		{
			if (zeroDate(column)) return null;
			throw e;
		}
	}

	/**
	 * Tell whether a date the driver cannot read is a "zero date" of MySQL / MariaDB (<code>0000-00-00</code>, e.g.
	 * the dates of WordPress drafts): it is read as no value.
	 */
	private boolean zeroDate(int column)
	{
		try
		{
			String text = rows.getString(column);
			return text == null || text.startsWith("0000-00-00");
		}
		catch (SQLException e)
		{
			return false;
		}
	}

	private static String plain(BigDecimal value)
	{
		if (value.signum() == 0) return "0";

		return value.stripTrailingZeros().toPlainString();
	}

	private int integer(String key, int fallback)
	{
		String value = definition.get(key);

		if (value == null || value.trim().isEmpty()) return fallback;

		try
		{
			return Integer.parseInt(value.trim());
		}
		catch (NumberFormatException e)
		{
			throw new ShellException("Source " + name() + ": " + key + " must be a number, not '" + value + "'");
		}
	}

	private Connection connect() throws SQLException, IOException
	{
		String dataSource = definition.get("datasource");
		if (dataSource != null && !dataSource.trim().isEmpty())
		{
			Function<String, DataSource> lookup = dataSources;
			DataSource found = lookup != null ? lookup.apply(dataSource.trim()) : null;
			if (found == null) throw new ShellException("Source " + name() + ": no data source '" + dataSource + "' (a DataSource service of the container)");

			pooled = true;
			return found.getConnection();
		}

		String url = definition.get("url");

		if (url == null || url.trim().isEmpty()) throw new ShellException("Source " + name() + ": the key url is required");

		Properties properties = new Properties();
		if (definition.get("username") != null) properties.setProperty("user", definition.get("username"));
		if (definition.get("password") != null) properties.setProperty("password", definition.get("password"));

		for (Map.Entry<String, String> entry : definition.entrySet())
		{
			if (entry.getKey().startsWith("property.")) properties.setProperty(entry.getKey().substring("property.".length()), entry.getValue());
		}

		String driver = definition.get("driver");
		if (driver != null && !driver.trim().isEmpty())
		{
			try
			{
				Class.forName(driver.trim());
			}
			catch (ClassNotFoundException e)
			{
				// not on the class path: looked up in driver.path below
			}
		}

		boolean known;

		try
		{
			known = DriverManager.getDriver(url) != null;
		}
		catch (SQLException e)
		{
			known = false;
		}

		if (known) return DriverManager.getConnection(url, properties);

		Driver found = driver(url);

		if (found == null) throw new SQLException("No JDBC driver for " + protocol(url) + ": put the driver jar in " + (definition.get("driver.path") != null ? definition.get("driver.path") : "libs/jdbc"));

		Connection connection = found.connect(url, properties);
		if (connection == null) throw new SQLException("The driver " + found.getClass().getName() + " does not accept " + protocol(url));

        return connection;
	}

	private static String protocol(String url)
	{
		return url.toLowerCase(Locale.ROOT).replaceAll("^(jdbc:[a-z0-9]+).*", "$1");
	}

	/**
	 * Find a driver accepting the URL among the jars of <code>driver.path</code>.
	 */
	private Driver driver(String url) throws SQLException, IOException
	{
		String folder = definition.get("driver.path");
		if (folder == null || !Files.isDirectory(Paths.get(folder))) return null;

		List<URL> jars = new ArrayList<>();
		try (DirectoryStream<Path> entries = Files.newDirectoryStream(Paths.get(folder), "*.jar"))
		{
			for (Path entry : entries) jars.add(entry.toUri().toURL());
		}

		if (jars.isEmpty()) return null;

		loader = new URLClassLoader(jars.toArray(new URL[0]), JdbcReader.class.getClassLoader());
		for (Driver driver : ServiceLoader.load(Driver.class, loader))
		{
			if (driver.acceptsURL(url)) return driver;
		}

		String name = definition.get("driver");
		if (name != null && !name.trim().isEmpty())
		{
			try
			{
				Object driver = Class.forName(name.trim(), true, loader).getDeclaredConstructor().newInstance();
				if (driver instanceof Driver && ((Driver) driver).acceptsURL(url)) return (Driver) driver;
			}
			catch (ReflectiveOperationException e)
			{
				throw new SQLException("Cannot load the driver " + name + " from " + folder + ": " + e, e);
			}
		}

		return null;
	}
}
