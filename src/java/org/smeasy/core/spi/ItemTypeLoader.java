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

import org.smeasy.core.api.exception.ItemTypeNotFoundException;
import org.smeasy.core.api.schema.ItemType;

import java.util.Set;

/**
 * Builds the description of an item type from the metadata of the platform.
 */
public interface ItemTypeLoader
{
	/**
	 * Load the description of an item type with all its attributes.
	 *
	 * @param name item type name
	 * @return item type description
	 * @throws ItemTypeNotFoundException if the item type does not exist
	 */
	default ItemType load(String name)
	{
		return load(name, Set.of());
	}

	/**
	 * Load the description of an item type, restricted to some attributes when possible.
	 *
	 * @param name       item type name
	 * @param attributes attributes to describe, empty for all
	 * @return item type description
	 * @throws ItemTypeNotFoundException if the item type does not exist
	 */
	ItemType load(String name, Set<String> attributes);
}
