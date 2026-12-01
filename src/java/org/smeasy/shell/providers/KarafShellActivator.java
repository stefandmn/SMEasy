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

import org.osgi.framework.BundleActivator;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceReference;
import org.osgi.util.tracker.ServiceTracker;
import org.osgi.util.tracker.ServiceTrackerCustomizer;

/**
 * Activator of <code>smeasy-shell</code> in OSGi: when the Karaf shell is present (its
 * <code>SessionFactory</code> service), registers the actions as Karaf commands <code>smeasy:&lt;action&gt;</code>
 * ({@link KarafCommands}). Without Karaf the bundle only offers the shell API. The connectors are the
 * <code>Connector</code> services (from <code>smeasy-osgi</code>), addressed by their <code>name</code> property.
 */
public final class KarafShellActivator implements BundleActivator
{
	private static final String SESSION_FACTORY = "org.apache.karaf.shell.api.console.SessionFactory";

	private ServiceTracker<Object, KarafCommands> tracker;

	@Override
	public void start(BundleContext context)
	{
		tracker = new ServiceTracker<>(context, SESSION_FACTORY, new ServiceTrackerCustomizer<Object, KarafCommands>()
		{
			@Override
			public KarafCommands addingService(ServiceReference<Object> reference)
			{
				try
				{
					return KarafCommands.register(context, context.getService(reference));
				}
				catch (NoClassDefFoundError e)
				{
					context.ungetService(reference);
					return null;
				}
			}

			@Override
			public void modifiedService(ServiceReference<Object> reference, KarafCommands commands)
			{
				// nothing to do
			}

			@Override
			public void removedService(ServiceReference<Object> reference, KarafCommands commands)
			{
				commands.unregister();
				context.ungetService(reference);
			}
		});
		tracker.open();
	}

	@Override
	public void stop(BundleContext context)
	{
		if (tracker != null) tracker.close();
	}
}
