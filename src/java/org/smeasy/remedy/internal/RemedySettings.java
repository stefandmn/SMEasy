package org.smeasy.remedy.internal;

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

import org.smeasy.core.api.config.ConnectorConfig;

import java.util.Map;

/**
 * Settings of the <code>remedy</code> adapter, read from {@link ConnectorConfig#extra()}:
 * <ul>
 * 	<li><code>auth.string</code>: AR authentication string (e.g. a Windows domain), optional;</li>
 * 	<li><code>locale</code>, <code>timezone</code>: locale and time zone of the AR session, optional.</li>
 * </ul>
 * Keys of the items: see {@link org.smeasy.core.api.config.KeyConfig}.
 *
 * @param authString  authentication string, <code>null</code> for none
 * @param locale      locale, <code>null</code> for the server default
 * @param timeZone    time zone, <code>null</code> for the server default
 */
public record RemedySettings(String authString, String locale, String timeZone)
{
	/**
	 * Read the settings of a connector configuration.
	 *
	 * @param config connector configuration
	 * @return settings
	 */
	public static RemedySettings from(ConnectorConfig config)
	{
		Map<String, String> extra = config.extra();
		return new RemedySettings(extra.get("auth.string"), extra.get("locale"), extra.get("timezone"));
	}
}
