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

import org.smeasy.core.api.exception.ConversionException;

/**
 * Converts between the raw format of a platform and a Java type.
 *
 * @param <T> Java type
 */
public interface TypeCodec<T>
{
	/**
	 * Get the Java type handled by this codec.
	 *
	 * @return Java type
	 */
	Class<T> javaType();

	/**
	 * Decode a raw value.
	 *
	 * @param raw raw value; an empty string means <code>null</code>
	 * @return decoded value
	 * @throws ConversionException if the raw value is invalid
	 */
	T decode(String raw);

	/**
	 * Encode a value to the raw format.
	 *
	 * @param value value; <code>null</code> is encoded as an empty string
	 * @return raw value
	 */
	String encode(T value);
}
