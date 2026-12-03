package org.smeasy.boot;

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

import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.Reader;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * Bootstrap of the SMEasy command line (<code>bin/smeasy-boot.jar</code>, also inside <code>bin/smeasy.exe</code> and
 * <code>bin/smeasy.run</code>), after the boot loader of <a href="https://github.com/stefandmn/AREasy">AREasy</a>: it
 * builds the class path at run time from what the installation holds and starts the shell.
 * <ul>
 * 	<li><b>Home:</b> the system property <code>smeasy.home</code> (set by the launchers), else the folder of the boot
 * 	jar (its parent when the jar is in <code>bin</code>); it is set as <code>smeasy.home</code> for the shell.</li>
 * 	<li><b>Class path:</b> every jar and zip file of <code>libs/</code> and of its sub-folders (<code>libs/optional</code>,
 * 	<code>libs/jdbc</code>, <code>libs/remedy</code>, ...), so that a library is used when it is there; then the
 * 	locations <code>boot.classpath.location.0</code>, <code>.1</code>, ... of the optional file
 * 	<code>conf/boot.properties</code> (a folder brings its jar files; <code>${smeasy.home}</code> is replaced).</li>
 * 	<li><b>Main class:</b> <code>boot.main</code> of <code>conf/boot.properties</code>, else the shell
 * 	(<code>org.smeasy.shell.SMEasyShell</code>), started with the new class loader as context class loader (the
 * 	connectors and the sources are found by <code>ServiceLoader</code>).</li>
 * 	<li><b>Logging:</b> the <code>org.slf4j.simpleLogger.*</code> keys of the optional <code>conf/logging.properties</code>
 * 	(level <code>warn</code> by default; <code>-D</code> options win).</li>
 * 	<li><b>Log levels of one command:</b> <code>-loglevel debug</code> (all of SMEasy) or
 * 	<code>-loglevel snow=debug,core.http=trace</code>, anywhere in the arguments, wins over the configuration; it is
 * 	taken out of the arguments before the shell starts.</li>
 * 	<li><b>Diagnostics:</b> <code>-Dsmeasy.boot.verbose=true</code> prints the home and the class path.</li>
 * </ul>
 */
public final class Main
{
	/** System property of the SMEasy home */
	public static final String HOME = "smeasy.home";

	/** System property printing the class path built */
	public static final String VERBOSE = "smeasy.boot.verbose";

	/** Main class started by default */
	public static final String SHELL = "org.smeasy.shell.SMEasyShell";

	/** Folder of the libraries in the SMEasy home */
	public static final String LIBS = "libs";

	/** Optional boot configuration in the SMEasy home */
	public static final String CONFIGURATION = "conf/boot.properties";

	/** Logging configuration of the command line in the SMEasy home (keys of slf4j-simple) */
	public static final String LOGGING = "conf/logging.properties";

	private static final String LOG_PREFIX = "org.slf4j.simpleLogger.";
	private static final String LOG_LEVEL = LOG_PREFIX + "defaultLogLevel";
	private static final String LOG_FILE = LOG_PREFIX + "logFile";
	private static final List<String> LEVELS = Arrays.asList("off", "error", "warn", "info", "debug", "trace");

	private Main()
	{
        //nothing here, just protect this class
	}

	/**
	 * Build the class path and start the main class with the arguments.
	 *
	 * @param args arguments of the main class
	 */
	public static void main(String[] args)
	{
		boolean verbose = Boolean.getBoolean(VERBOSE);
		Path home = home();
		System.setProperty(HOME, home.toString());
		for (Map.Entry<String, String> entry : logging(home).entrySet())
		{
			if (System.getProperty(entry.getKey()) == null) System.setProperty(entry.getKey(), entry.getValue());
		}

		// -loglevel of this command wins over conf/logging.properties and SMEASY_OPTS; taken out of the arguments
		List<String> arguments = new ArrayList<>(Arrays.asList(args));
		try
		{
			String levels = takeLogLevel(arguments);
			if (levels != null) applyLogLevels(levels);
		}
		catch (IllegalArgumentException e)
		{
			System.err.println("Error: " + e.getMessage());
			System.exit(2);
		}
		args = arguments.toArray(new String[0]);

		Properties configuration = configuration(home);
		Classpath classpath = classpath(home, configuration);
		String main = configuration.getProperty("boot.main", SHELL).trim();

		if (verbose)
		{
			System.err.println("SMEasy home: " + home);
			for (Path component : classpath.components()) System.err.println("Class path: " + component);
		}

		ClassLoader loader = classpath.loader(Main.class.getClassLoader());
		Thread.currentThread().setContextClassLoader(loader);
		appendLog(loader);

		try
		{
			Method method = loader.loadClass(main).getMethod("main", String[].class);
			method.invoke(null, (Object) args);
		}
		catch (ClassNotFoundException e)
		{
			System.err.println("Error: " + main + " not found: the SMEasy jars are missing in " + home.resolve(LIBS));
			System.exit(1);
		}
		catch (InvocationTargetException e)
		{
			Throwable cause = e.getCause() != null ? e.getCause() : e;
			System.err.println("Error: " + cause);
			if (verbose) cause.printStackTrace();
			System.exit(1);
		}
		catch (ReflectiveOperationException e)
		{
			System.err.println("Error: cannot start " + main + ": " + e);
			System.exit(1);
		}
	}

	/**
	 * Get the SMEasy home: the system property {@value #HOME}, else the folder of the boot jar (its parent for a jar in
	 * <code>bin</code>), else the working directory.
	 *
	 * @return home folder
	 */
	static Path home()
	{
		String property = System.getProperty(HOME);
		if (property != null && !property.trim().isEmpty()) return Paths.get(property.trim()).toAbsolutePath().normalize();

		try
		{
			Path code = Paths.get(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toAbsolutePath();
			Path folder = Files.isRegularFile(code) ? code.getParent() : code;
			if (folder != null && folder.getFileName() != null && folder.getFileName().toString().equals("bin") && folder.getParent() != null)
			{
				folder = folder.getParent();
			}
			if (folder != null) return folder.normalize();
		}
		catch (URISyntaxException | SecurityException | NullPointerException e)
		{
			// unknown location of the boot jar
		}

		return Paths.get("").toAbsolutePath();
	}

	/**
	 * Build the class path: <code>libs/</code> with its sub-folders, then the locations of the configuration.
	 *
	 * @param home          SMEasy home
	 * @param configuration boot configuration
	 * @return class path
	 */
	static Classpath classpath(Path home, Properties configuration)
	{
		Classpath classpath = new Classpath();
		classpath.addTree(home.resolve(LIBS));

		for (int index = 0; ; index++)
		{
			String location = configuration.getProperty("boot.classpath.location." + index);
			if (location == null || location.trim().isEmpty()) break;

			Path path = Paths.get(location.trim().replace("${" + HOME + "}", home.toString()));
			classpath.addComponent(path.isAbsolute() ? path : home.resolve(path));
		}

		return classpath;
	}

	/**
	 * Make slf4j-simple append to the log file instead of replacing it at every command (it opens the file without
	 * append): the file is opened here in append mode and given to slf4j-simple as a cached <code>System.err</code>,
	 * then the real <code>System.err</code> is put back, so that the errors of the command still go to the console.
	 *
	 * @param loader class loader of the libraries
	 */
	static void appendLog(ClassLoader loader)
	{
		String target = System.getProperty(LOG_FILE);
		if (target == null || target.equals("System.out") || target.equals("System.err")) return;

		PrintStream console = System.err;
		try
		{
			PrintStream file = new PrintStream(new FileOutputStream(target, true), true, StandardCharsets.UTF_8);
			System.setProperty(LOG_FILE, "System.err");
			System.setProperty(LOG_PREFIX + "cacheOutputStream", "true");
			System.setErr(file);

			// the first logger reads the configuration and keeps the current System.err: the file
			loader.loadClass("org.slf4j.LoggerFactory").getMethod("getLogger", String.class).invoke(null, Main.class.getName());
		}
		catch (IOException e)
		{
			console.println("Warning: cannot open the log file " + target + ": " + e.getMessage() + "; logs on the console");
		}
		catch (ReflectiveOperationException | LinkageError e)
		{
			// no SLF4J in libs/: nothing logs
		}
		finally
		{
			System.setErr(console);
		}
	}

	/**
	 * Take <code>-loglevel &lt;value&gt;</code> out of the arguments.
	 *
	 * @param arguments arguments, changed
	 * @return value, <code>null</code> when the option is not given
	 */
	static String takeLogLevel(List<String> arguments)
	{
		for (int i = 0; i < arguments.size(); i++)
		{
			if (!arguments.get(i).equals("-loglevel")) continue;

			arguments.remove(i);
			if (i >= arguments.size()) throw new IllegalArgumentException("-loglevel needs a level, e.g. -loglevel debug");
			return arguments.remove(i);
		}
		return null;
	}

	/**
	 * Get the slf4j-simple settings of a <code>-loglevel</code> value: a level for all of SMEasy (<code>debug</code>),
	 * or parts and levels (<code>snow=debug,core.http=trace</code>, a part under <code>org.smeasy</code> or a full
	 * name). A level for all of SMEasy also replaces the levels of its parts.
	 *
	 * @param value option value
	 * @return settings by key; a <code>null</code> value removes the key
	 */
	static Map<String, String> logLevels(String value)
	{
		Map<String, String> settings = new LinkedHashMap<>();
		for (String part : value.split(","))
		{
			String text = part.trim();
			if (text.isEmpty()) continue;

			int equal = text.indexOf('=');
			String logger = equal > 0 ? text.substring(0, equal).trim() : "";
			String level = (equal > 0 ? text.substring(equal + 1) : text).trim().toLowerCase(java.util.Locale.ROOT);
			if (!LEVELS.contains(level)) throw new IllegalArgumentException("Unknown log level '" + level + "' (" + String.join(", ", LEVELS) + ")");
			if (equal == 0) throw new IllegalArgumentException("-loglevel: missing part before '=' in '" + text + "'");

			if (logger.isEmpty())
			{
				// all of SMEasy: the levels of its parts given before (file, SMEASY_OPTS) do not apply for this command
				for (String key : System.getProperties().stringPropertyNames())
				{
					if (key.startsWith(LOG_PREFIX + "log.org.smeasy.")) settings.put(key, null);
				}
				logger = "org.smeasy";
			}
			else if (!logger.startsWith("org.") && !logger.startsWith("com.")) logger = "org.smeasy." + logger;

			settings.put(LOG_PREFIX + "log." + logger, level);
		}
		return settings;
	}

	private static void applyLogLevels(String value)
	{
		for (Map.Entry<String, String> setting : logLevels(value).entrySet())
		{
			if (setting.getValue() == null) System.clearProperty(setting.getKey());
			else System.setProperty(setting.getKey(), setting.getValue());
		}
	}

	/**
	 * Get the logging settings: the <code>org.slf4j.simpleLogger.*</code> keys of <code>conf/logging.properties</code>
	 * (optional), with the level <code>warn</code> when none is given; a relative log file is in the home (its folder
	 * is created). The caller sets them as system properties, except those already given (<code>-D</code>).
	 *
	 * @param home SMEasy home
	 * @return settings by key
	 */
	static Map<String, String> logging(Path home)
	{
		Map<String, String> settings = new LinkedHashMap<>();
		Properties file = read(home.resolve(LOGGING));

		for (String key : file.stringPropertyNames())
		{
			String value = file.getProperty(key).trim();
			if (key.startsWith(LOG_PREFIX) && !value.isEmpty()) settings.put(key, value);
		}
		settings.putIfAbsent(LOG_LEVEL, "warn");

		String target = settings.get(LOG_FILE);
		if (target != null && !target.equals("System.out") && !target.equals("System.err"))
		{
			Path log = Paths.get(target);
			if (!log.isAbsolute()) log = home.resolve(log);
			try
			{
				if (log.getParent() != null) Files.createDirectories(log.getParent());
			}
			catch (IOException e)
			{
				System.err.println("Warning: cannot create the folder of " + log + ": " + e.getMessage());
			}
			settings.put(LOG_FILE, log.toString());
		}
		return settings;
	}

	/**
	 * Read <code>conf/boot.properties</code> of the home, empty when it does not exist.
	 *
	 * @param home SMEasy home
	 * @return configuration
	 */
	static Properties configuration(Path home)
	{
		return read(home.resolve(CONFIGURATION));
	}

	private static Properties read(Path file)
	{
		Properties configuration = new Properties();
		if (!Files.isRegularFile(file)) return configuration;

		try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8))
		{
			configuration.load(in);
		}
		catch (IOException e)
		{
			System.err.println("Warning: cannot read " + file + ": " + e.getMessage());
		}

		return configuration;
	}
}
