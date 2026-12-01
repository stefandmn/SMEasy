package org.smeasy.shell;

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
 * Error of a shell command: wrong usage, missing option, unknown connector or action. Errors of the platforms keep
 * their own exceptions ({@link org.smeasy.core.api.exception.SMEasyException}).
 */
public class ShellException extends RuntimeException
{
	private static final long serialVersionUID = 1L;

	/**
	 * Create the exception.
	 *
	 * @param message message
	 */
	public ShellException(String message)
	{
		super(message);
	}

	/**
	 * Create the exception with a cause.
	 *
	 * @param message message
	 * @param cause   cause
	 */
	public ShellException(String message, Throwable cause)
	{
		super(message, cause);
	}
}
