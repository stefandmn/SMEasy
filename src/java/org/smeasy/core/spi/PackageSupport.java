package org.smeasy.core.spi;

/*
 * Copyright (c) 2026-2027 SMEasy Runtime
 *
 * This library, SMEasy Runtime and API for ServiceNow and BMC Helix,
 * is free software ("Licensed Software"); you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software Foundation;
 * either version 3 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * including but not limited to, the implied warranty of MERCHANTABILITY, NONINFRINGEMENT,
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

import java.io.OutputStream;
import java.util.List;
import java.util.Map;

/**
 * Optional capability of a connector: the <b>packages</b> of configuration changes of its platform, listed and
 * exported to an XML file. A connector that has it implements this interface besides
 * {@link org.smeasy.core.api.Connector}:
 * <ul>
 * 	<li>ServiceNow: a package is an <b>update set</b>; the export is the XML file of the platform (<code>unload</code>
 * 	of a <code>sys_remote_update_set</code> and its <code>sys_update_xml</code> records), as "Export to XML" gives;</li>
 * 	<li>AR System over the AR Java API (<code>remedy</code>): a package is a <b>packing list</b>; the export is the
 * 	AR XML definition file of the objects it references and of the packing list itself.</li>
 * </ul>
 * ServiceNow also exports a whole <b>application</b> as one update set, built from the current version of each of
 * its objects ({@link #exportApplication(String, Map, OutputStream)}), as "Publish to Update Set" of Studio gives it.
 * Packages are exported only: the import stays a task of the platform tools.
 */
public interface PackageSupport
{
	/**
	 * A package of the platform.
	 *
	 * @param id          identifier (ServiceNow: sys_id of the update set; AR System: the name)
	 * @param name        name
	 * @param state       state (ServiceNow: in progress, complete, ...), <code>null</code> if the platform has none
	 * @param application application or scope, <code>null</code> if none
	 * @param description description, <code>null</code> if none
	 */
	record Package(String id, String name, String state, String application, String description)
	{
        //nothing to be done here
	}

	/**
	 * Get the packages of the platform.
	 *
	 * @param filter text the names contain (case-insensitive), <code>null</code> for all
	 * @return packages, sorted by name
	 */
	List<Package> packages(String filter);

	/**
	 * Export a package to an XML file.
	 *
	 * @param name identifier or name of the package; a name must designate one package only
	 * @param out  stream receiving the XML (not closed)
	 * @return number of objects exported (records of the update set, objects of the packing list)
	 * @throws org.smeasy.core.api.exception.SMEasyException if the package does not exist, is ambiguous or cannot be
	 *                                                       read
	 */
	int exportPackage(String name, OutputStream out);

	/**
	 * Export an application as one package, built from the current version of each of its objects; nothing is
	 * written on the platform.
	 *
	 * @param application identifier or scope of the application
	 * @param previous    objects of the previous release, name and definition (ServiceNow: the updates of its update
	 *                    set, name and payload): an object of it deleted since is exported as a deletion;
	 *                    <code>null</code> or empty for no deletions
	 * @param out         stream receiving the XML (not closed)
	 * @return number of objects exported
	 * @throws UnsupportedOperationException if the platform has no applications
	 */
	default int exportApplication(String application, Map<String, String> previous, OutputStream out)
	{
		throw new UnsupportedOperationException("Applications are not exported for this platform");
	}
}
