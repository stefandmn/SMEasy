package org.smeasy.osgi;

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

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.Constants;
import org.osgi.framework.ServiceReference;
import org.osgi.framework.launch.Framework;
import org.osgi.framework.launch.FrameworkFactory;
import org.osgi.service.cm.Configuration;
import org.osgi.service.cm.ConfigurationAdmin;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The module jars as OSGi bundles, in an embedded Felix framework with Felix ConfigAdmin: the bundles resolve and
 * start, <code>smeasy-osgi</code> finds the adapters and creates connectors from factory configurations.
 * The connector classes seen here come from the bundles, so services are checked by their properties and class
 * names only. Runs from <code>ant 3.0.TestBuild</code> (system property <code>smeasy.bundles</code>).
 */
@EnabledIfSystemProperty(named = "smeasy.bundles", matches = ".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OsgiBundlesTest
{
	private static final String CONNECTOR = "org.smeasy.core.api.Connector";
	private static final long TIMEOUT = 5000;

	private Path storage;
	private Framework framework;
	private BundleContext context;
	private final Map<String, Bundle> bundles = new HashMap<>();

	@BeforeAll
	void startFramework() throws Exception
	{
		storage = Files.createTempDirectory("smeasy-osgi");

		Map<String, String> config = new HashMap<>();
		config.put(Constants.FRAMEWORK_STORAGE, storage.toString());
		config.put(Constants.FRAMEWORK_STORAGE_CLEAN, Constants.FRAMEWORK_STORAGE_CLEAN_ONFIRSTINIT);
		// SLF4J and the ConfigAdmin API come from the class path, as Karaf provides them from pax-logging / Felix CM
		config.put(Constants.FRAMEWORK_SYSTEMPACKAGES_EXTRA, "org.slf4j;version=2.0.16,org.slf4j.spi;version=2.0.16,"
				+ "org.slf4j.event;version=2.0.16,org.slf4j.helpers;version=2.0.16,org.osgi.service.cm;version=1.6.0");

		framework = ServiceLoader.load(FrameworkFactory.class).iterator().next().newFramework(config);
		framework.start();
		context = framework.getBundleContext();

		List<File> files = new ArrayList<>();
		files.addAll(jars(System.getProperty("smeasy.libs"), "jackson-"));
		files.addAll(jars(System.getProperty("smeasy.tools"), "org.apache.felix.configadmin-"));
		// smeasy-remedy is left out: it needs the AR Java API of BMC as a bundle (com.bmc.arsys.api), not available here
		for (File bundle : jars(System.getProperty("smeasy.bundles"), "smeasy-"))
		{
			if (!bundle.getName().startsWith("smeasy-remedy")) files.add(bundle);
		}

		List<Bundle> installed = new ArrayList<>();
		for (File file : files) installed.add(context.installBundle(file.toURI().toString()));
		for (Bundle bundle : installed)
		{
			bundle.start();
			bundles.put(bundle.getSymbolicName(), bundle);
		}
	}

	@AfterAll
	void stopFramework() throws Exception
	{
		if (framework != null)
		{
			framework.stop();
			framework.waitForStop(TIMEOUT);
		}
		if (storage != null)
		{
			try (Stream<Path> paths = Files.walk(storage))
			{
				paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
			}
		}
	}

	private static List<File> jars(String directory, String prefix)
	{
		File[] files = new File(directory).listFiles((dir, name) -> name.startsWith(prefix) && name.endsWith(".jar"));
		assertNotNull(files, "no directory " + directory);
		Arrays.sort(files);
		return Arrays.asList(files);
	}

	private ServiceReference<?> await(String filter, boolean present) throws Exception
	{
		long end = System.currentTimeMillis() + TIMEOUT;
		while (true)
		{
			ServiceReference<?>[] references = context.getAllServiceReferences(null, filter);
			if (present && references != null) return references[0];
			if (!present && references == null) return null;
			if (System.currentTimeMillis() > end) fail((present ? "No service " : "Service still registered ") + filter);
			Thread.sleep(20);
		}
	}

	private ConfigurationAdmin configurationAdmin()
	{
		ServiceReference<ConfigurationAdmin> reference = context.getServiceReference(ConfigurationAdmin.class);
		assertNotNull(reference, "ConfigurationAdmin service");
		return context.getService(reference);
	}

	private static Hashtable<String, Object> snow(String name)
	{
		Hashtable<String, Object> properties = new Hashtable<>();
		properties.put("name", name);
		properties.put("url", "http://127.0.0.1:9");
		properties.put("auth.type", "basic");
		properties.put("username", "user");
		properties.put("password", "pw");
		return properties;
	}

	@Test
	void bundlesResolveWithoutInternalExports()
	{
		for (String name : new String[] { "org.smeasy.core", "org.smeasy.snow", "org.smeasy.helix", "org.smeasy.osgi" })
		{
			assertEquals(Bundle.ACTIVE, bundles.get(name).getState(), name);
		}

		String exports = bundles.get("org.smeasy.snow").getHeaders().get(Constants.EXPORT_PACKAGE);
		assertTrue(exports.startsWith("org.smeasy.snow;"));
		assertFalse(exports.contains(".impl"));
		assertNull(bundles.get("org.smeasy.osgi").getHeaders().get(Constants.EXPORT_PACKAGE));
	}

	@Test
	void adaptersGetAFactoryAndTheRegistryKnowsThem() throws Exception
	{
		await("(&(objectClass=org.osgi.service.cm.ManagedServiceFactory)(service.pid=org.smeasy.snow))", true);
		await("(&(objectClass=org.osgi.service.cm.ManagedServiceFactory)(service.pid=org.smeasy.helix))", true);
		await("(&(objectClass=org.smeasy.core.spi.ConnectorProvider)(type=helix))", true);

		Object registry = context.getService(await("(objectClass=org.smeasy.core.spi.ConnectorRegistry)", true));
		Object types = registry.getClass().getMethod("types").invoke(registry);
		assertEquals(2, ((java.util.Set<?>) types).size());
		assertTrue(((java.util.Set<?>) types).containsAll(Arrays.asList("snow", "helix")));
	}

	@Test
	void configurationCreatesUpdatesAndRemovesAConnector() throws Exception
	{
		Configuration configuration = configurationAdmin().createFactoryConfiguration("org.smeasy.snow", "?");
		configuration.update(snow("pdi"));

		ServiceReference<?> connector = await("(&(objectClass=" + CONNECTOR + ")(name=pdi))", true);
		assertEquals("snow", connector.getProperty("type"));
		assertEquals(configuration.getPid(), connector.getProperty("smeasy.pid"));
		List<String> classes = Arrays.asList((String[]) connector.getProperty(Constants.OBJECTCLASS));
		assertTrue(classes.contains("org.smeasy.snow.ServiceNowConnector"));
		assertTrue(classes.contains("org.smeasy.core.http.HttpConnector"));
		assertEquals("org.smeasy.snow.ServiceNowConnector", context.getService(connector).getClass().getName());

		configuration.update(snow("pdi2"));
		await("(&(objectClass=" + CONNECTOR + ")(name=pdi2))", true);
		await("(&(objectClass=" + CONNECTOR + ")(name=pdi))", false);

		configuration.delete();
		await("(&(objectClass=" + CONNECTOR + ")(name=pdi2))", false);
	}

	@Test
	void nameFromTheFileName() throws Exception
	{
		Hashtable<String, Object> properties = snow("ignored");
		properties.remove("name");
		properties.put("felix.fileinstall.filename", "file:/opt/karaf/etc/org.smeasy.snow-fromfile.cfg");
		Configuration configuration = configurationAdmin().createFactoryConfiguration("org.smeasy.snow", "?");
		configuration.update(properties);

		await("(&(objectClass=" + CONNECTOR + ")(name=fromfile))", true);
		configuration.delete();
		await("(&(objectClass=" + CONNECTOR + ")(name=fromfile))", false);
	}

	@Test
	void fileNamesGiveTheName()
	{
		assertEquals("pdi", ConnectorFactory.fileName("file:/opt/karaf/etc/org.smeasy.snow-pdi.cfg"));
		assertEquals("pdi copy", ConnectorFactory.fileName("file:/opt/karaf/etc/org.smeasy.snow-pdi%20copy.cfg"), "URL decoded");
		assertEquals("pdi-test", ConnectorFactory.fileName("/opt/karaf/etc/org.smeasy.snow-pdi-test.cfg"));
		assertNull(ConnectorFactory.fileName("file:/opt/karaf/etc/org.smeasy.snow.pdi.cfg"), "no dash, no name");
		assertNull(ConnectorFactory.fileName(null));
	}

	@Test
	void wrongTypeGivesNoConnector() throws Exception
	{
		Hashtable<String, Object> properties = snow("wrong");
		properties.put("type", "helix");
		Configuration configuration = configurationAdmin().createFactoryConfiguration("org.smeasy.snow", "?");
		configuration.update(properties);

		Hashtable<String, Object> helix = snow("itsm");
		Configuration other = configurationAdmin().createFactoryConfiguration("org.smeasy.helix", "?");
		other.update(helix);

		await("(&(objectClass=" + CONNECTOR + ")(name=itsm)(type=helix))", true);
		assertNull(context.getAllServiceReferences(CONNECTOR, "(name=wrong)"));

		configuration.delete();
		other.delete();
	}

	@Test
	void stoppingAnAdapterRemovesItsConnectors() throws Exception
	{
		Configuration configuration = configurationAdmin().createFactoryConfiguration("org.smeasy.helix", "?");
		configuration.update(snow("stopped"));
		await("(&(objectClass=" + CONNECTOR + ")(name=stopped))", true);

		Bundle helix = bundles.get("org.smeasy.helix");
		helix.stop();
		try
		{
			await("(&(objectClass=" + CONNECTOR + ")(name=stopped))", false);
			await("(&(objectClass=org.osgi.service.cm.ManagedServiceFactory)(service.pid=org.smeasy.helix))", false);
		}
		finally
		{
			helix.start();
			configuration.delete();
		}
		await("(&(objectClass=org.osgi.service.cm.ManagedServiceFactory)(service.pid=org.smeasy.helix))", true);
	}
}
