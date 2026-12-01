package org.smeasy.core.api.model;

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

import org.smeasy.core.api.schema.AttributeDefinition;
import org.smeasy.core.api.schema.AttributeType;

import java.util.Objects;

/**
 * Attribute (field) of an item, holding its value and a private <code>modified</code> flag.
 * <p>
 * The public setter {@link #setValue(Object)} marks the attribute as modified; values loaded from the server
 * by connectors through {@link #load(Object, String)} do not. Only modified attributes are sent on update.
 * <p>
 * Metadata accessors delegate to a shared, immutable {@link AttributeDefinition}, which is <code>null</code>
 * for items created in lightweight mode ({@link CoreItem#of(String)}).
 */
public class Attribute
{
	private final String name;
	private final AttributeDefinition definition;
	private Object value;
	private String displayValue;
	private boolean modified;

	/**
	 * Create an empty, unmodified attribute.
	 *
	 * @param name       attribute name
	 * @param definition shared definition, <code>null</code> in lightweight mode
	 */
	public Attribute(String name, AttributeDefinition definition)
	{
		this.name = Objects.requireNonNull(name, "name");
		this.definition = definition;
	}

	/**
	 * Get the attribute name.
	 *
	 * @return attribute name
	 */
	public String getName()
	{
		return name;
	}

	/**
	 * Get the shared definition of this attribute.
	 *
	 * @return definition, <code>null</code> when metadata was not loaded
	 */
	public AttributeDefinition getDefinition()
	{
		return definition;
	}

	/**
	 * Get the value, as loaded from the server (raw) or as set by the caller.
	 *
	 * @return value or <code>null</code>
	 */
	public Object getValue()
	{
		return value;
	}

	/**
	 * Get the display value, as returned by the server. It is never parsed.
	 *
	 * @return display value, <code>null</code> if not loaded or after a local change
	 */
	public String getDisplayValue()
	{
		return displayValue;
	}

	/**
	 * Set the value and mark the attribute as modified. The display value is cleared, being no longer valid.
	 *
	 * @param value new value
	 */
	public void setValue(Object value)
	{
		this.value = value;
		this.displayValue = null;
		this.modified = true;
	}

	/**
	 * Check if the value was changed by the caller since loading or since the last successful write.
	 *
	 * @return <code>true</code> if modified
	 */
	public boolean isModified()
	{
		return modified;
	}

	/**
	 * Check if the attribute is read-only.
	 *
	 * @return <code>true</code> if read-only; <code>false</code> when metadata is not available
	 */
	public boolean isReadOnly()
	{
		return definition != null && definition.readOnly();
	}

	/**
	 * Check if the attribute is mandatory.
	 *
	 * @return <code>true</code> if mandatory; <code>false</code> when metadata is not available
	 */
	public boolean isMandatory()
	{
		return definition != null && definition.mandatory();
	}

	/**
	 * Get the portable type of the attribute.
	 *
	 * @return attribute type, {@link AttributeType#UNKNOWN} when metadata is not available
	 */
	public AttributeType getType()
	{
		return definition != null ? definition.type() : AttributeType.UNKNOWN;
	}

	/**
	 * Get the maximum length of the attribute.
	 *
	 * @return size, <code>null</code> if not limited or unknown
	 */
	public Integer getSize()
	{
		return definition != null ? definition.size() : null;
	}

	/**
	 * Get the list of options of the attribute.
	 *
	 * @return options, <code>null</code> if the attribute has no list of values or metadata is not available
	 */
	public AttributeDefinition.EnumSpec getOptions()
	{
		return definition != null ? definition.options() : null;
	}

	/**
	 * Load a value from the server, without changing the <code>modified</code> flag. Used by connectors; the
	 * application sets values with {@link #setValue(Object)}.
	 *
	 * @param value        raw value
	 * @param displayValue display value, <code>null</code> if not available
	 */
	public void load(Object value, String displayValue)
	{
		this.value = value;
		this.displayValue = displayValue;
	}

	/**
	 * Clear the <code>modified</code> flag, after a successful write.
	 */
	void markClean()
	{
		this.modified = false;
	}

	/**
	 * Get a textual representation of the attribute.
	 *
	 * @return name, value and modified flag
	 */
	@Override
	public String toString()
	{
		return name + "=" + value + (modified ? " (modified)" : "");
	}
}
