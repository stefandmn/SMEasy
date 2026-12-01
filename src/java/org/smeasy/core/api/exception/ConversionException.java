package org.smeasy.core.api.exception;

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
 * Thrown when a value cannot be converted to the requested Java type.
 */
public class ConversionException extends SMEasyException
{
	@java.io.Serial
	private static final long serialVersionUID = 1L;

	/** Attribute name. */
	private final String attribute;

	/** Requested Java type. */
	private final Class<?> expectedType;

	/** Raw value that could not be converted. */
	private final String rawValue;

	/**
	 * Constructs a new <code>ConversionException</code>.
	 *
	 * @param message      the error message
	 * @param attribute    attribute name
	 * @param expectedType requested Java type
	 * @param rawValue     raw value that could not be converted
	 * @param cause        the exception or error that caused this exception to be thrown
	 */
	public ConversionException(String message, String attribute, Class<?> expectedType, String rawValue, Throwable cause)
	{
		super(message, null, cause);
		this.attribute = attribute;
		this.expectedType = expectedType;
		this.rawValue = rawValue;
	}

	/**
	 * Get the attribute name.
	 *
	 * @return attribute name
	 */
	public String getAttribute()
	{
		return attribute;
	}

	/**
	 * Get the requested Java type.
	 *
	 * @return expected type
	 */
	public Class<?> getExpectedType()
	{
		return expectedType;
	}

	/**
	 * Get the raw value that could not be converted.
	 *
	 * @return raw value
	 */
	public String getRawValue()
	{
		return rawValue;
	}
}
