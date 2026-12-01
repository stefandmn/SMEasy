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
 * Thrown when an item (record) does not exist.
 */
public class ItemNotFoundException extends NotFoundException
{
	@java.io.Serial
	private static final long serialVersionUID = 1L;

	/**
	 * Constructs a new <code>ItemNotFoundException</code> with specified detail message.
	 *
	 * @param message the error message
	 */
	public ItemNotFoundException(String message)
	{
		super(message);
	}

	/**
	 * Constructs a new <code>ItemNotFoundException</code> with specified detail message and error details.
	 *
	 * @param message the error message
	 * @param details context and native details of the error
	 */
	public ItemNotFoundException(String message, ErrorDetails details)
	{
		super(message, details);
	}

	/**
	 * Constructs a new <code>ItemNotFoundException</code> with specified detail message, error details and cause.
	 *
	 * @param message the error message
	 * @param details context and native details of the error
	 * @param cause   the exception or error that caused this exception to be thrown
	 */
	public ItemNotFoundException(String message, ErrorDetails details, Throwable cause)
	{
		super(message, details, cause);
	}
}
