package org.smeasy.core.spi;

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

import org.smeasy.core.api.model.CoreItem;

import java.util.Map;

/**
 * Optional capability of a connector: a <b>merge with options of the platform</b> for one call, besides
 * {@link org.smeasy.core.api.Connector#merge(CoreItem, String...)} which uses the options of the connector
 * configuration. AR System over the AR Java API (<code>remedy</code>), options of <code>mergeEntry</code> as the
 * <code>merge.*</code> settings:
 * <ul>
 * 	<li><code>type</code>: <code>dupmerge</code>, <code>dupoverwrite</code>, <code>duperror</code>, <code>dupnewid</code>
 * 	or the AR number;</li>
 * 	<li><code>options</code>: <code>norequired</code>, <code>nopattern</code>, <code>noworkflow</code> (comma separated);</li>
 * 	<li><code>multimatch</code>: several entries matching the keys, <code>nothing</code> (change none),
 * 	<code>first</code> or <code>all</code>.</li>
 * </ul>
 */
public interface MergeSupport
{
	/**
	 * Merge an item on its keys with options for this call; an option not given keeps the value of the connector
	 * configuration.
	 *
	 * @param item          item with the key values
	 * @param options       merge options of the platform by name (e.g. <code>type</code>, <code>options</code>,
	 *                      <code>multimatch</code>)
	 * @param keyAttributes attributes identifying the entry
	 * @return the merged item
	 * @throws IllegalArgumentException for an unknown option or value
	 */
	CoreItem mergeWith(CoreItem item, Map<String, String> options, String... keyAttributes);
}
