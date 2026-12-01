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

import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.BundleEvent;
import org.osgi.framework.Constants;
import org.osgi.framework.ServiceRegistration;
import org.osgi.service.cm.ManagedServiceFactory;
import org.osgi.util.tracker.BundleTracker;
import org.osgi.util.tracker.BundleTrackerCustomizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smeasy.core.spi.ConnectorProvider;
import org.smeasy.core.spi.ConnectorRegistry;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Hashtable;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Connector providers of the running bundles (extender pattern): every active bundle that declares
 * <code>META-INF/services/org.smeasy.core.spi.ConnectorProvider</code> in its own content contributes its providers.
 * For each provider the registry registers the provider as a service and a {@link ConnectorFactory}; when the bundle
 * stops, the factory closes its connectors and everything is unregistered. The first bundle providing a connector
 * type wins; a second provider of the same type is ignored with a warning.
 */
public final class ProviderRegistry implements ConnectorRegistry, BundleTrackerCustomizer<List<ProviderRegistry.Contribution>>
{
	/** Prefix of the factory PIDs (<code>org.smeasy.snow</code>, <code>org.smeasy.helix</code>, ...). */
	public static final String PID_PREFIX = "org.smeasy.";

	private static final Logger LOG = LoggerFactory.getLogger(ProviderRegistry.class);
	private static final String SERVICES = "META-INF/services/" + ConnectorProvider.class.getName();

	private final BundleContext context;
	private final BundleTracker<List<Contribution>> tracker;
	private final Map<String, ConnectorProvider> providers = Collections.synchronizedMap(new LinkedHashMap<String, ConnectorProvider>());

	/**
	 * Registrations made for one provider.
	 */
	static final class Contribution
	{
		private final String type;
		private final ConnectorFactory factory;
		private final ServiceRegistration<ConnectorProvider> provider;
		private final ServiceRegistration<ManagedServiceFactory> managed;

		private Contribution(String type, ConnectorFactory factory, ServiceRegistration<ConnectorProvider> provider,
							 ServiceRegistration<ManagedServiceFactory> managed)
		{
			this.type = type;
			this.factory = factory;
			this.provider = provider;
			this.managed = managed;
		}
	}

	/**
	 * Create the registry.
	 *
	 * @param context context of the <code>smeasy-osgi</code> bundle
	 */
	public ProviderRegistry(BundleContext context)
	{
		this.context = context;
		this.tracker = new BundleTracker<>(context, Bundle.STARTING | Bundle.ACTIVE, this);
	}

	/**
	 * Start tracking the bundles.
	 */
	public void open()
	{
		tracker.open();
	}

	/**
	 * Stop tracking: every connector is closed and every service unregistered.
	 */
	public void close()
	{
		tracker.close();
	}

	@Override
	public Optional<ConnectorProvider> provider(String type)
	{
		return Optional.ofNullable(providers.get(type));
	}

	@Override
	public Set<String> types()
	{
		synchronized (providers)
		{
			return Collections.unmodifiableSet(new LinkedHashSet<>(providers.keySet()));
		}
	}

	@Override
	public List<Contribution> addingBundle(Bundle bundle, BundleEvent event)
	{
		URL services = bundle.getEntry(SERVICES);
		if (services == null) return null;

		List<Contribution> contributions = new ArrayList<>();
		for (String className : classNames(bundle, services))
		{
			try
			{
				ConnectorProvider provider = (ConnectorProvider) bundle.loadClass(className).getDeclaredConstructor().newInstance();
				Contribution contribution = register(provider);
				if (contribution != null) contributions.add(contribution);
			}
			catch (ReflectiveOperationException | ClassCastException | LinkageError e)
			{
				LOG.error("Bundle {}: cannot create connector provider {}", bundle.getSymbolicName(), className, e);
			}
		}

		return contributions.isEmpty() ? null : contributions;
	}

	@Override
	public void modifiedBundle(Bundle bundle, BundleEvent event, List<Contribution> contributions)
	{
		// nothing to do: STARTING -> ACTIVE keeps the providers
	}

	@Override
	public void removedBundle(Bundle bundle, BundleEvent event, List<Contribution> contributions)
	{
		for (Contribution contribution : contributions)
		{
			unregister(contribution.managed);
			contribution.factory.close();
			unregister(contribution.provider);
			providers.remove(contribution.type);
			LOG.info("Connector type '{}' removed (bundle {})", contribution.type, bundle.getSymbolicName());
		}
	}

	private Contribution register(ConnectorProvider provider)
	{
		String type = provider.type();
		synchronized (providers)
		{
			if (providers.containsKey(type))
			{
				LOG.warn("Connector type '{}' is already provided; {} ignored", type, provider.getClass().getName());
				return null;
			}
			providers.put(type, provider);
		}

		Hashtable<String, Object> properties = new Hashtable<>();
		properties.put("type", type);
		ServiceRegistration<ConnectorProvider> providerRegistration = context.registerService(ConnectorProvider.class, provider, properties);

		ConnectorFactory factory = new ConnectorFactory(context, provider);
		Hashtable<String, Object> factoryProperties = new Hashtable<>();
		factoryProperties.put(Constants.SERVICE_PID, PID_PREFIX + type);
		factoryProperties.put("type", type);
		ServiceRegistration<ManagedServiceFactory> managed = context.registerService(ManagedServiceFactory.class, factory, factoryProperties);

		LOG.info("Connector type '{}' available, factory PID {}", type, PID_PREFIX + type);
		return new Contribution(type, factory, providerRegistration, managed);
	}

	private static List<String> classNames(Bundle bundle, URL services)
	{
		List<String> names = new ArrayList<>();
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(services.openStream(), StandardCharsets.UTF_8)))
		{
			String line;
			while ((line = reader.readLine()) != null)
			{
				int comment = line.indexOf('#');
				String name = (comment >= 0 ? line.substring(0, comment) : line).trim();
				if (!name.isEmpty()) names.add(name);
			}
		}
		catch (IOException e)
		{
			LOG.error("Bundle {}: cannot read {}", bundle.getSymbolicName(), SERVICES, e);
		}

		return names;
	}

	private static void unregister(ServiceRegistration<?> registration)
	{
		try
		{
			registration.unregister();
		}
		catch (IllegalStateException e)
		{
			// already unregistered (framework stopping)
		}
	}
}
