package org.smeasy.core.api.schema;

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

import org.smeasy.core.api.Connector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Description of an item type (a table on ServiceNow, a form on Remedy), returned by
 * {@link Connector#describe(String)} and cached by the connector.
 *
 * @param name       item type name
 * @param label      label displayed to users
 * @param hierarchy  item type names from this type up to the root (e.g. <code>incident, task</code>);
 *                   contains only this type when there is no inheritance
 * @param attributes attribute definitions
 */
public record ItemType(String name, String label, List<String> hierarchy, List<AttributeDefinition> attributes)
{
	/**
	 * Validates the components and applies defaults.
	 *
	 * @param name       item type name
	 * @param label      label displayed to users
	 * @param hierarchy  item type names from this type up to the root (e.g. <code>incident, task</code>); contains only this type when there is no inheritance
	 * @param attributes attribute definitions
	 */
	public ItemType
	{
		Objects.requireNonNull(name, "name");
		hierarchy = hierarchy != null ? Collections.unmodifiableList(new ArrayList<>(hierarchy)) : Collections.singletonList(name);
		attributes = attributes != null ? Collections.unmodifiableList(new ArrayList<>(attributes)) : Collections.<AttributeDefinition>emptyList();
	}

	/**
	 * Find the definition of an attribute by name.
	 *
	 * @param attribute attribute name
	 * @return the definition, <code>null</code> if the attribute does not exist
	 */
	public AttributeDefinition attribute(String attribute)
	{
		for (AttributeDefinition definition : attributes)
		{
			if (definition.name().equals(attribute)) return definition;
		}

		return null;
	}
}
