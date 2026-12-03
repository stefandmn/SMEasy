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

import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceRegistration;
import org.osgi.service.cm.ConfigurationException;
import org.osgi.service.cm.ManagedServiceFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smeasy.core.api.Connector;
import org.smeasy.core.api.config.ConfigMapper;
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.exception.SMEasyException;
import org.smeasy.core.spi.ConnectorProvider;
import org.smeasy.core.spi.SecretResolver;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Dictionary;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <code>ManagedServiceFactory</code> of one connector type (factory PID <code>org.smeasy.&lt;type&gt;</code>). Each
 * configuration is mapped with {@link ConfigMapper} (keys as in a connector properties file; <code>type</code> may be
 * omitted; <code>name</code> may be omitted for a file <code>etc/org.smeasy.&lt;type&gt;-&lt;name&gt;.cfg</code>, which gives the
 * name) and gives one {@link Connector}, registered as service with the properties
 * <code>name</code>, <code>type</code> and <code>smeasy.pid</code> (also under its class names, e.g.
 * <code>org.smeasy.core.http.HttpConnector</code> for {@code invoke}). An updated configuration closes and replaces
 * the connector; a deleted one unregisters and closes it.
 */
public final class ConnectorFactory implements ManagedServiceFactory
{
	private static final Logger log = LoggerFactory.getLogger(ConnectorFactory.class);

	private final BundleContext context;
	private final ConnectorProvider provider;

	/** Property of Karaf (Felix FileInstall) giving the file of a configuration */
	static final String FILE_NAME = "felix.fileinstall.filename";

    private final Map<String, Registered> connectors = new HashMap<>();

    private boolean closed;

	private static final class Registered
	{
		private final Connector connector;
		private final ServiceRegistration<?> registration;

		private Registered(Connector connector, ServiceRegistration<?> registration)
		{
			this.connector = connector;
			this.registration = registration;
		}
	}

	/**
	 * Create the factory.
	 *
	 * @param context  context of the <code>smeasy-osgi</code> bundle
	 * @param provider connector provider
	 */
	public ConnectorFactory(BundleContext context, ConnectorProvider provider)
	{
		this.context = context;
		this.provider = provider;
	}

	@Override
	public String getName()
	{
		return "SMEasy connector factory (" + provider.type() + ")";
	}

	/**
	 * Get the connector name given by a configuration file: <code>org.smeasy.&lt;type&gt;-&lt;name&gt;.cfg</code> gives
	 * <code>&lt;name&gt;</code>.
	 *
	 * @param file file of the configuration (Karaf: <code>felix.fileinstall.filename</code>, a URL or a path), may be
	 *             <code>null</code>
	 * @return name, <code>null</code> if the file name has no name part
	 */
	static String fileName(Object file)
	{
		if (file == null) return null;

		String path = String.valueOf(file);
		// Karaf gives a URL (file:/.../org.smeasy.snow-pdi%20copy.cfg): decoded, so that the name is "pdi copy"
		if (path.startsWith("file:"))
		{
			try
			{
				path = java.nio.file.Paths.get(java.net.URI.create(path)).toString();
			}
			catch (IllegalArgumentException | java.nio.file.FileSystemNotFoundException e)
			{
				// not a file URL: the text as it is
			}
		}
		String base = path.substring(Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1);
		if (base.endsWith(".cfg")) base = base.substring(0, base.length() - ".cfg".length());
		else if (base.endsWith(".config")) base = base.substring(0, base.length() - ".config".length());

		int dash = base.indexOf('-');
		String name = dash > 0 && base.startsWith(ProviderRegistry.PID_PREFIX) ? base.substring(dash + 1).trim() : "";
		return name.isEmpty() ? null : name;
	}

	@Override
	public synchronized void updated(String pid, Dictionary<String, ?> properties) throws ConfigurationException
	{
		if (closed) return;

		Map<String, Object> values = new LinkedHashMap<>();
		Enumeration<String> keys = properties.keys();

		while (keys.hasMoreElements())
		{
			String key = keys.nextElement();
			values.put(key, properties.get(key));
		}

		// without a name key, the name of the file: etc/org.smeasy.snow-pdi.cfg is the connector pdi (as on the command line)
		Object name = values.get("name");
		if (name == null || String.valueOf(name).trim().isEmpty())
		{
			String file = fileName(values.get(FILE_NAME));
			if (file != null) values.put("name", file);
		}

		log.debug("Configuration {} received for connector '{}' (type {})", pid, values.get("name"), provider.type());
		Object type = values.get("type");

		if (type == null) values.put("type", provider.type());
		else if (!provider.type().equals(String.valueOf(type).trim()))
		{
			log.error("Configuration {} has type '{}', expected '{}': no connector", pid, type, provider.type());
			throw new ConfigurationException("type", "Configuration " + pid + " has type '" + type + "', expected '" + provider.type() + "'");
		}

		Connector connector;

		try
		{
			ConnectorConfig config = ConfigMapper.fromMap(values, SecretResolver.defaults());
			connector = provider.create(config);
		}
		catch (SMEasyException | IllegalArgumentException e)
		{
			log.error("Configuration {}: no connector, {}", pid, e.getMessage());
			throw new ConfigurationException(null, "Configuration " + pid + ": " + e.getMessage(), e);
		}

		remove(pid);

		Hashtable<String, Object> serviceProperties = new Hashtable<>();
		serviceProperties.put("name", connector.name());
		serviceProperties.put("type", connector.type());
		serviceProperties.put("smeasy.pid", pid);

		ServiceRegistration<?> registration = context.registerService(classNames(connector), connector, serviceProperties);
		connectors.put(pid, new Registered(connector, registration));

        log.info("Connector '{}' ({}) registered from configuration {}", connector.name(), connector.type(), pid);
	}

	@Override
	public synchronized void deleted(String pid)
	{
		remove(pid);
	}

	/**
	 * Unregister and close every connector of this factory; later configurations are ignored.
	 */
	public synchronized void close()
	{
		closed = true;
		for (String pid : new ArrayList<>(connectors.keySet())) remove(pid);
	}

	/**
	 * Get the identifiers of the configurations that currently have a connector.
	 *
	 * @return configuration PIDs
	 */
	public synchronized List<String> pids()
	{
		return Collections.unmodifiableList(new ArrayList<>(connectors.keySet()));
	}

	private void remove(String pid)
	{
		Registered registered = connectors.remove(pid);
		if (registered == null) return;

		try
		{
			registered.registration.unregister();
		}
		catch (IllegalStateException e)
		{
			// already unregistered (framework stopping)
		}

		try
		{
			registered.connector.close();
		}
		catch (RuntimeException e)
		{
			log.warn("Connector '{}': close failed", registered.connector.name(), e);
		}

		log.info("Connector '{}' ({}) unregistered", registered.connector.name(), registered.connector.type());
	}

	private static String[] classNames(Connector connector)
	{
		List<String> names = new ArrayList<>();
		names.add(Connector.class.getName());

		for (Class<?> type = connector.getClass(); type != null && type != Object.class; type = type.getSuperclass())
		{
			if (Connector.class.isAssignableFrom(type) && !names.contains(type.getName())) names.add(type.getName());
		}

		return names.toArray(new String[0]);
	}
}
