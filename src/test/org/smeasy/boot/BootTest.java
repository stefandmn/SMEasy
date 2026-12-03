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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The bootstrap of the command line: class path from <code>libs/</code> and its sub-folders, extra locations, home.
 */
class BootTest
{
	@TempDir
	Path home;

	private Path jar(String path, String resource) throws IOException
	{
		Path file = home.resolve(path);
		Files.createDirectories(file.getParent());
		try (OutputStream out = Files.newOutputStream(file); JarOutputStream jar = new JarOutputStream(out))
		{
			jar.putNextEntry(new JarEntry(resource));
			jar.write(path.getBytes(StandardCharsets.UTF_8));
			jar.closeEntry();
		}
		return file;
	}

	@Test
	void everyJarOfLibsAndItsSubFolders() throws IOException
	{
		jar("libs/smeasy-core.jar", "core.txt");
		jar("libs/optional/kafka-clients.jar", "kafka.txt");
		jar("libs/jdbc/ojdbc11.jar", "oracle.txt");
		jar("libs/remedy/deep/arapi.jar", "arapi.txt");
		Files.write(home.resolve("libs/README.txt"), "not a jar".getBytes(StandardCharsets.UTF_8));
		jar("extra/plugin.jar", "plugin.txt");

		Properties configuration = new Properties();
		configuration.setProperty("boot.classpath.location.0", "${smeasy.home}/extra");
		configuration.setProperty("boot.classpath.location.2", "never/read");

		Classpath classpath = Main.classpath(home, configuration);
		List<Path> components = classpath.components();
		assertEquals(6, components.size(), "4 jars of libs, the folder extra and its jar: " + components);
		assertTrue(components.contains(home.resolve("libs/remedy/deep/arapi.jar").toAbsolutePath().normalize()), "sub-folders at any depth");
		assertFalse(components.toString().contains("README"));

		ClassLoader loader = classpath.loader(null);
		for (String resource : new String[]{"core.txt", "kafka.txt", "oracle.txt", "arapi.txt", "plugin.txt"})
		{
			assertNotNull(loader.getResource(resource), resource);
		}

		assertEquals(0, new Classpath().addTree(home.resolve("missing")));
	}

	@Test
	void loggingFromTheConfigurationFolder() throws IOException
	{
		assertEquals("warn", Main.logging(home).get("org.slf4j.simpleLogger.defaultLogLevel"), "warn without a file");

		Files.createDirectories(home.resolve("conf"));
		Files.write(home.resolve("conf/logging.properties"), ("org.slf4j.simpleLogger.defaultLogLevel = debug\n"
				+ "org.slf4j.simpleLogger.logFile = logs/smeasy.log\n#org.slf4j.simpleLogger.showDateTime = true\nother.key = x\n")
				.getBytes(StandardCharsets.UTF_8));

		java.util.Map<String, String> logging = Main.logging(home);
		assertEquals("debug", logging.get("org.slf4j.simpleLogger.defaultLogLevel"));
		assertEquals(home.resolve("logs/smeasy.log").toString(), logging.get("org.slf4j.simpleLogger.logFile"), "relative to the home");
		assertTrue(Files.isDirectory(home.resolve("logs")), "folder of the log file created");
		assertFalse(logging.containsKey("other.key"), "only the keys of slf4j-simple");
		assertEquals(2, logging.size(), "commented keys left out");
	}

	@Test
	void logLevelOfOneCommand()
	{
		java.util.List<String> arguments = new java.util.ArrayList<>(java.util.Arrays.asList("count", "incident", "-loglevel", "snow=debug,core.http=trace", "-config", "pdi"));
		assertEquals("snow=debug,core.http=trace", Main.takeLogLevel(arguments));
		assertEquals(java.util.Arrays.asList("count", "incident", "-config", "pdi"), arguments, "taken out of the arguments");
		assertNull(Main.takeLogLevel(arguments));

		java.util.Map<String, String> parts = Main.logLevels("snow=debug,core.http=TRACE,org.apache.kafka=warn");
		assertEquals("debug", parts.get("org.slf4j.simpleLogger.log.org.smeasy.snow"));
		assertEquals("trace", parts.get("org.slf4j.simpleLogger.log.org.smeasy.core.http"));
		assertEquals("warn", parts.get("org.slf4j.simpleLogger.log.org.apache.kafka"), "a full name kept");

		System.setProperty("org.slf4j.simpleLogger.log.org.smeasy.snow.impl", "info");
		try
		{
			java.util.Map<String, String> all = Main.logLevels("debug");
			assertEquals("debug", all.get("org.slf4j.simpleLogger.log.org.smeasy"));
			assertTrue(all.containsKey("org.slf4j.simpleLogger.log.org.smeasy.snow.impl") && all.get("org.slf4j.simpleLogger.log.org.smeasy.snow.impl") == null,
					"a level for all of SMEasy removes the levels of its parts");
		}
		finally
		{
			System.clearProperty("org.slf4j.simpleLogger.log.org.smeasy.snow.impl");
		}

		assertThrows(IllegalArgumentException.class, () -> Main.logLevels("verbose"));
		assertThrows(IllegalArgumentException.class, () -> Main.takeLogLevel(new java.util.ArrayList<>(java.util.Arrays.asList("list", "-loglevel"))));
	}

	@Test
	void homeAndConfiguration() throws IOException
	{
		String before = System.getProperty(Main.HOME);
		try
		{
			System.setProperty(Main.HOME, home.toString());
			assertEquals(home.toAbsolutePath().normalize(), Main.home());
		}
		finally
		{
			if (before != null) System.setProperty(Main.HOME, before);
			else System.clearProperty(Main.HOME);
		}

		assertTrue(Main.configuration(home).isEmpty(), "conf/boot.properties is optional");
		Files.createDirectories(home.resolve("conf"));
		Files.write(home.resolve("conf/boot.properties"), "boot.main = org.example.Other\n".getBytes(StandardCharsets.UTF_8));
		assertEquals("org.example.Other", Main.configuration(home).getProperty("boot.main"));
	}
}
