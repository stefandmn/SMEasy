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

import org.smeasy.core.api.model.CoreItem;

import java.util.List;

/**
 * Thrown when a composite operation succeeded only partially, for example the record was created but one of
 * the attachments could not be uploaded. {@link #getResult()} gives the state that was written.
 */
public class PartialFailureException extends SMEasyException
{
	@java.io.Serial
	private static final long serialVersionUID = 1L;

	/** Item as written on the server. */
	private final transient CoreItem result;

	/** Errors of the failed steps. */
	private final List<SMEasyException> failures;

	/**
	 * Constructs a new <code>PartialFailureException</code>.
	 *
	 * @param message  the error message
	 * @param details  context and native details of the error
	 * @param result   item as written on the server
	 * @param failures errors of the failed steps
	 */
	public PartialFailureException(String message, ErrorDetails details, CoreItem result, List<SMEasyException> failures)
	{
		super(message, details, failures != null && !failures.isEmpty() ? failures.get(0) : null);
		this.result = result;
		this.failures = failures != null ? List.copyOf(failures) : List.of();
	}

	/**
	 * Get the item as written on the server.
	 *
	 * @return written item
	 */
	public CoreItem getResult()
	{
		return result;
	}

	/**
	 * Get the errors of the failed steps.
	 *
	 * @return failures, never <code>null</code>
	 */
	public List<SMEasyException> getFailures()
	{
		return failures;
	}
}
