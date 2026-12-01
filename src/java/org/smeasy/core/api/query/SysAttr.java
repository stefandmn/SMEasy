package org.smeasy.core.api.query;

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

/**
 * System fields of an item, usable in sorting and criteria independently of their native names.
 * <p>
 * Each system field has a reserved attribute name starting with <code>$</code> (e.g. <code>$createdOn</code>),
 * translated by the adapter into the native name (e.g. <code>sys_created_on</code>).
 */
public enum SysAttr
{
	/** Item identifier. */
	ID("$id"),

	/** Creation time. */
	CREATED_ON("$createdOn"),

	/** Creator. */
	CREATED_BY("$createdBy"),

	/** Modification time. */
	MODIFIED_ON("$modifiedOn"),

	/** Modifier. */
	MODIFIED_BY("$modifiedBy");

	private final String attribute;

	SysAttr(String attribute)
	{
		this.attribute = attribute;
	}

	/**
	 * Get the reserved attribute name of this system field.
	 *
	 * @return reserved name, e.g. <code>$id</code>
	 */
	public String attribute()
	{
		return attribute;
	}

	/**
	 * Find the system field designated by a reserved attribute name.
	 *
	 * @param attribute attribute name
	 * @return the system field, <code>null</code> if the name is not a reserved one
	 */
	public static SysAttr fromAttribute(String attribute)
	{
		for (SysAttr value : values())
		{
			if (value.attribute.equals(attribute)) return value;
		}

		return null;
	}
}
