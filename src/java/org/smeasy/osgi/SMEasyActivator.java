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

import org.osgi.framework.BundleActivator;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceRegistration;
import org.smeasy.core.spi.ConnectorRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Activator of the <code>smeasy-osgi</code> bundle. It starts a {@link ProviderRegistry} that finds the adapters
 * in the other bundles and registers, per connector type:
 * <ul>
 * 	<li>the adapter's {@link org.smeasy.core.spi.ConnectorProvider} as a service (property <code>type</code>);</li>
 * 	<li>a {@link ConnectorFactory} as a <code>ManagedServiceFactory</code> with the factory PID
 * 	<code>org.smeasy.&lt;type&gt;</code>: each configuration (e.g. <code>etc/org.smeasy.snow-pdi.cfg</code> in
 * 	Karaf) gives a {@link org.smeasy.core.api.Connector} service with the properties <code>name</code> and
 * 	<code>type</code>.</li>
 * </ul>
 * The registry itself is registered as {@link ConnectorRegistry} service, for applications that create connectors
 * programmatically ({@link java.util.ServiceLoader} does not work across bundles). Core and adapters stay free of
 * OSGi; no Declarative Services.
 */
public final class SMEasyActivator implements BundleActivator
{
	private static final Logger log = LoggerFactory.getLogger(SMEasyActivator.class);

	private ProviderRegistry registry;
	private ServiceRegistration<ConnectorRegistry> registration;

	@Override
	public void start(BundleContext context)
	{
		registry = new ProviderRegistry(context);
		registry.open();

		registration = context.registerService(ConnectorRegistry.class, registry, null);
		log.info("SMEasy {} started: connector types are taken from the adapter bundles", context.getBundle().getVersion());
	}

	@Override
	public void stop(BundleContext context)
	{
		if (registration != null) registration.unregister();
		if (registry != null) registry.close();

		registration = null;
		registry = null;
		log.info("SMEasy stopped: connectors closed");
	}
}
