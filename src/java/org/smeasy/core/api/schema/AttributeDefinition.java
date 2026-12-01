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

import org.smeasy.core.api.model.Attribute;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Shared, immutable definition (metadata) of an attribute. One definition is shared by all items of the same
 * type; {@link Attribute} delegates its metadata accessors to it.
 *
 * @param id              native identifier: field ID on Remedy, <code>sys_id</code> of the <code>sys_dictionary</code>
 *                        record on ServiceNow (metadata only, operations always use <code>name</code>)
 * @param name            identifier used in all operations
 * @param label           label displayed to users
 * @param type            portable type
 * @param nativeType      native type, e.g. <code>glide_date_time</code> or <code>SELECTION</code>
 * @param size            maximum length, <code>null</code> if not limited or unknown
 * @param readOnly        <code>true</code> if the attribute cannot be written
 * @param mandatory       <code>true</code> if a value is required on create
 * @param referenceTarget target item type for references, <code>null</code> otherwise
 * @param options         list of options, <code>null</code> if the attribute has no list of values
 */
public record AttributeDefinition(String id, String name, String label, AttributeType type, String nativeType,
								  Integer size, boolean readOnly, boolean mandatory, String referenceTarget,
								  EnumSpec options)
{
	/**
	 * Behaviour of an attribute having a list of options.
	 */
	public enum EnumMode
	{
		/** The attribute has no list of options. */
		NONE,

		/** Drop-down list; an empty ("-- None --") value is allowed. */
		DROPDOWN_WITH_NONE,

		/** The options are only suggestions; any value is accepted. */
		SUGGESTION,

		/** Drop-down list; a value from the list is required. */
		DROPDOWN_WITHOUT_NONE
	}

	/**
	 * One option from the list of values of an attribute.
	 *
	 * @param storedValue    value stored in the database (e.g. <code>2</code> for the incident state "In Progress")
	 * @param label          label displayed to users
	 * @param order          display order (sequence)
	 * @param dependentValue value of the attribute this option depends on, <code>null</code> if not dependent
	 */
	public record EnumOption(Object storedValue, String label, int order, String dependentValue)
	{
		/**
		 * Validates the components.
		 *
		 * @param storedValue    value stored in the database
		 * @param label          label displayed to users
		 * @param order          display order (sequence)
		 * @param dependentValue value of the attribute this option depends on, <code>null</code> if not dependent
		 */
		public EnumOption
		{
			Objects.requireNonNull(storedValue, "storedValue");
		}
	}

	/**
	 * List of options of an attribute.
	 *
	 * @param mode    behaviour of the list
	 * @param options available options, ordered as defined by the platform
	 */
	public record EnumSpec(EnumMode mode, List<EnumOption> options)
	{
		/**
		 * Validates the components and applies defaults.
		 *
		 * @param mode    behaviour of the list
		 * @param options available options, ordered as defined by the platform
		 */
		public EnumSpec
		{
			mode = mode != null ? mode : EnumMode.NONE;
			options = options != null ? Collections.unmodifiableList(new ArrayList<>(options)) : Collections.<EnumOption>emptyList();
		}

		/**
		 * Find the option having the given stored value. Values are compared by their string form, so
		 * <code>2</code> and <code>"2"</code> designate the same option.
		 *
		 * @param storedValue stored value to search for
		 * @return the matching option, <code>null</code> if none
		 */
		public EnumOption find(Object storedValue)
		{
			if (storedValue == null) return null;

			String key = String.valueOf(storedValue);
			for (EnumOption option : options)
			{
				if (key.equals(String.valueOf(option.storedValue()))) return option;
			}

			return null;
		}
	}

	/**
	 * Validates the components and applies defaults.
	 *
	 * @param id              native identifier
	 * @param name            identifier used in all operations
	 * @param label           label displayed to users
	 * @param type            portable type
	 * @param nativeType      native type
	 * @param size            maximum length, <code>null</code> if not limited or unknown
	 * @param readOnly        <code>true</code> if the attribute cannot be written
	 * @param mandatory       <code>true</code> if a value is required on create
	 * @param referenceTarget target item type for references, <code>null</code> otherwise
	 * @param options         list of options, <code>null</code> if the attribute has no list of values
	 */
	public AttributeDefinition
	{
		Objects.requireNonNull(name, "name");
		type = type != null ? type : AttributeType.UNKNOWN;
	}

	/**
	 * Create a minimal definition, having only a name and a type.
	 *
	 * @param name attribute name
	 * @param type portable type
	 * @return new definition
	 */
	public static AttributeDefinition of(String name, AttributeType type)
	{
		return new AttributeDefinition(null, name, name, type, null, null, false, false, null, null);
	}
}
