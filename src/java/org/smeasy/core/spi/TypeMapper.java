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

import org.smeasy.core.api.schema.AttributeType;

/**
 * Maps native types of a platform to portable attribute types.
 */
@FunctionalInterface
public interface TypeMapper
{
	/**
	 * Map a native type.
	 *
	 * @param nativeType native type, e.g. <code>glide_date_time</code>
	 * @param scalarType native scalar type, used when the native type is not known; <code>null</code> if none
	 * @return portable type, {@link AttributeType#UNKNOWN} when not mapped
	 */
	AttributeType map(String nativeType, String scalarType);
}
