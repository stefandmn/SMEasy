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

import java.util.List;

/**
 * Thrown when the platform or the library rejects the data of an operation (HTTP 400, mandatory attributes,
 * invalid options, business rules or data policies).
 */
public class ValidationException extends SMEasyException
{
	@java.io.Serial
	private static final long serialVersionUID = 1L;

	/** Validation errors per attribute. */
	private final List<FieldError> fieldErrors;

	/**
	 * Constructs a new <code>ValidationException</code> with specified detail message and field errors.
	 *
	 * @param message     the error message
	 * @param fieldErrors validation errors per attribute
	 */
	public ValidationException(String message, List<FieldError> fieldErrors)
	{
		this(message, null, fieldErrors, null);
	}

	/**
	 * Constructs a new <code>ValidationException</code> with specified detail message, error details and field errors.
	 *
	 * @param message     the error message
	 * @param details     context and native details of the error
	 * @param fieldErrors validation errors per attribute
	 */
	public ValidationException(String message, ErrorDetails details, List<FieldError> fieldErrors)
	{
		this(message, details, fieldErrors, null);
	}

	/**
	 * Constructs a new <code>ValidationException</code> with all information.
	 *
	 * @param message     the error message
	 * @param details     context and native details of the error
	 * @param fieldErrors validation errors per attribute
	 * @param cause       the exception or error that caused this exception to be thrown
	 */
	public ValidationException(String message, ErrorDetails details, List<FieldError> fieldErrors, Throwable cause)
	{
		super(message, details, cause);
		this.fieldErrors = fieldErrors != null ? List.copyOf(fieldErrors) : List.of();
	}

	/**
	 * Get the validation errors per attribute.
	 *
	 * @return field errors, never <code>null</code>
	 */
	public List<FieldError> getFieldErrors()
	{
		return fieldErrors;
	}
}
