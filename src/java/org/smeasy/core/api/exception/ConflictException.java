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

import org.smeasy.core.api.Connector;

/**
 * Thrown when the stored item was changed concurrently: version mismatch on an optimistic update, or a lost
 * claim on {@link Connector#updateIf}.
 */
public class ConflictException extends SMEasyException
{
	@java.io.Serial
	private static final long serialVersionUID = 1L;

	/** Version the caller expected. */
	private final Long expectedVersion;

	/** Version found on the server. */
	private final Long actualVersion;

	/**
	 * Constructs a new <code>ConflictException</code> with specified detail message.
	 *
	 * @param message the error message
	 */
	public ConflictException(String message)
	{
		this(message, null, null, null, null);
	}

	/**
	 * Constructs a new <code>ConflictException</code> with specified detail message and error details.
	 *
	 * @param message the error message
	 * @param details context and native details of the error
	 */
	public ConflictException(String message, ErrorDetails details)
	{
		this(message, details, null, null, null);
	}

	/**
	 * Constructs a new <code>ConflictException</code> with all information.
	 *
	 * @param message         the error message
	 * @param details         context and native details of the error
	 * @param expectedVersion version the caller expected, <code>null</code> if unknown
	 * @param actualVersion   version found on the server, <code>null</code> if unknown
	 * @param cause           the exception or error that caused this exception to be thrown
	 */
	public ConflictException(String message, ErrorDetails details, Long expectedVersion, Long actualVersion, Throwable cause)
	{
		super(message, details, cause);
		this.expectedVersion = expectedVersion;
		this.actualVersion = actualVersion;
	}

	/**
	 * Get the version the caller expected.
	 *
	 * @return expected version or <code>null</code>
	 */
	public Long getExpectedVersion()
	{
		return expectedVersion;
	}

	/**
	 * Get the version found on the server.
	 *
	 * @return actual version or <code>null</code>
	 */
	public Long getActualVersion()
	{
		return actualVersion;
	}
}
