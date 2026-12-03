package org.smeasy.snow.impl;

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
 * Adapter specific settings, read from {@link ConnectorConfig#extra()}:
 *
 * <table border="1">
 * 	<caption>ServiceNow settings</caption>
 * 	<tr><td><b>language</b></td><td>language of the choice labels loaded by <code>describe</code> (default <code>en</code>)</td></tr>
 * 	<tr><td><b>strict.tables</b></td><td><code>true</code> to reject configuration tables (extending <code>sys_metadata</code>) in <code>newItem</code> (default <code>false</code>)</td></tr>
 * 	<tr><td><b>check.attributes</b></td><td><code>true</code> (default) to check the attributes of criteria and sorts before a
 * 	search or count: ServiceNow ignores a condition on an unknown field without an error, so a typing error would give
 * 	wrong results; one small call (the fields asked for, one record), or the table description when already loaded</td></tr>
 * </table>
 *
 * Keys of the items: see {@link org.smeasy.core.api.config.KeyConfig} (<code>keys.display</code>,
 * <code>keys.linked</code>).
 *
 * @param language      choice language
 * @param strictTables    reject configuration tables
 * @param checkAttributes check the attributes of criteria and sorts
 */
public record ServiceNowSettings(String language, boolean strictTables, boolean checkAttributes)
{
	/**
	 * Read the settings of a connector.
	 *
	 * @param config connector configuration
	 * @return settings
	 */
	public static ServiceNowSettings from(ConnectorConfig config)
	{
		Map<String, String> extra = config.extra();

		return new ServiceNowSettings(extra.getOrDefault("language", "en"), Boolean.parseBoolean(extra.getOrDefault("strict.tables", "false")),
				!"false".equalsIgnoreCase(extra.getOrDefault("check.attributes", "true").trim()));
	}
}
