package org.smeasy.shell.providers;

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

import org.apache.karaf.log.core.LogService;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceReference;
import org.osgi.service.cm.Configuration;
import org.osgi.service.cm.ConfigurationAdmin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.PrintStream;
import java.util.Collections;
import java.util.Dictionary;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Log levels of one Karaf command (<code>smeasy:&lt;action&gt; ... -loglevel debug</code>): set through the Karaf log
 * service (as <code>log:set</code>) before the command and put back after it. The levels are those of Karaf, so for
 * the time of the command they apply to the whole Karaf instance.
 */
final class KarafLogging
{
	private static final Logger log = LoggerFactory.getLogger(KarafLogging.class);

	/** Level that removes the level of a logger (back to the level of its parent) */
	private static final String DEFAULT = "DEFAULT";

	/** Configuration of pax-logging (etc/org.ops4j.pax.logging.cfg) */
	private static final String PAX_LOGGING = "org.ops4j.pax.logging";

	/** Time given to the logging backend to take a new level, in milliseconds */
	private static final long WAIT = 2000;

	private final BundleContext bundle;
	private final LogService service;
	private final Map<String, String> previous;

	private KarafLogging(BundleContext bundle, LogService service, Map<String, String> previous)
	{
		this.bundle = bundle;
		this.service = service;
		this.previous = previous;
	}

	/**
	 * Set the levels, keeping the current ones.
	 *
	 * @param bundle  context of the shell bundle
	 * @param levels  levels by logger name (lower case)
	 * @param console console of the session, for a warning
	 * @return the levels to put back, <code>null</code> if the Karaf log service is not available
	 */
	static KarafLogging apply(BundleContext bundle, Map<String, String> levels, PrintStream console)
	{
		LogService service;

		try
		{
			ServiceReference<LogService> reference = bundle.getServiceReference(LogService.class);
			service = reference != null ? bundle.getService(reference) : null;
		}
		catch (NoClassDefFoundError e)
		{
			service = null;
		}
		if (service == null)
		{
			console.println("Warning: -loglevel ignored, the Karaf log service is not available (feature log)");
			return null;
		}

		// levels set explicitly in the Karaf configuration (as log:get ALL); the others are inherited from a parent
		Map<String, String> configured = service.getLevel("ALL");
		Map<String, String> previous = new LinkedHashMap<>();

        for (Map.Entry<String, String> level : levels.entrySet())
		{
			String explicit = configured != null ? configured.get(level.getKey()) : null;
			previous.put(level.getKey(), explicit != null && !explicit.trim().isEmpty() ? explicit : DEFAULT);

			String target = level.getValue().toUpperCase(Locale.ROOT);
			service.setLevel(level.getKey(), target);
			await(service, level.getKey(), target);
			log.info("Log level of {} set to {} for one command (was {})", level.getKey(), target, previous.get(level.getKey()));
		}

		return new KarafLogging(bundle, service, previous);
	}

	/**
	 * Put the levels back as they were before the command.
	 */
	void restore()
	{
		for (Map.Entry<String, String> level : previous.entrySet())
		{
			try
			{
				service.setLevel(level.getKey(), level.getValue());
				if (DEFAULT.equals(level.getValue())) forget(level.getKey());
				log.info("Log level of {} put back to {}", level.getKey(), level.getValue());
			}
			catch (RuntimeException e)
			{
				log.warn("Log level of {} not put back to {}: {}", level.getKey(), level.getValue(), e.getMessage());
			}
		}
	}

	/**
	 * Remove the logger name that Karaf leaves in the configuration of pax-logging after a level is set back to
	 * <code>DEFAULT</code> (<code>log4j2.logger.&lt;id&gt;.name</code> without a level), so that
	 * <code>etc/org.ops4j.pax.logging.cfg</code> is as it was before the command.
	 */
	private void forget(String logger)
	{
		try
		{
			ServiceReference<ConfigurationAdmin> reference = bundle.getServiceReference(ConfigurationAdmin.class);
			if (reference == null) return;

			Configuration configuration = bundle.getService(reference).getConfiguration(PAX_LOGGING, null);
			Dictionary<String, Object> properties = configuration.getProperties();
			if (properties == null) return;

			boolean changed = false;

			for (String key : Collections.list(properties.keys()))
			{
				if (!key.startsWith("log4j2.logger.") || !key.endsWith(".name") || !logger.equals(String.valueOf(properties.get(key)))) continue;

				String id = key.substring(0, key.length() - ".name".length());
				if (properties.get(id + ".level") != null) continue;

				properties.remove(key);
				changed = true;
			}

			if (changed) configuration.update(properties);
		}
		catch (IOException | RuntimeException | NoClassDefFoundError e)
		{
			log.debug("Configuration of pax-logging not cleaned for {}: {}", logger, e.toString());
		}
	}

	/**
	 * Wait until the logging backend reports the new level (the change goes through the configuration of pax-logging).
	 */
	private static void await(LogService service, String logger, String level)
	{
		long end = System.currentTimeMillis() + WAIT;
		while (System.currentTimeMillis() < end)
		{
			Map<String, String> current = service.getLevel(logger);
			if (current != null && level.equalsIgnoreCase(current.get(logger))) return;
			try
			{
				Thread.sleep(50);
			}
			catch (InterruptedException e)
			{
				Thread.currentThread().interrupt();
				return;
			}
		}
	}
}
