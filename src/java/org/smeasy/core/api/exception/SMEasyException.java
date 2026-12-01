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
 * The base class of all exceptions thrown by this library. All exceptions are unchecked and categorized by cause;
 * each one carries the context and the native details of the error ({@link ErrorDetails}).
 * <p>
 * The message has the format
 * <code>[servicenow:pdi] create incident: 403 Access denied – &lt;native message&gt;</code>.
 */
public class SMEasyException extends RuntimeException
{
	@java.io.Serial
	private static final long serialVersionUID = 1L;

	/** Context and native details of the error. */
	private final ErrorDetails details;

	/**
	 * Constructs a new <code>SMEasyException</code> with specified detail message.
	 *
	 * @param message the error message
	 */
	public SMEasyException(String message)
	{
		this(message, null, null);
	}

	/**
	 * Constructs a new <code>SMEasyException</code> with specified detail message and cause.
	 *
	 * @param message the error message
	 * @param cause   the exception or error that caused this exception to be thrown
	 */
	public SMEasyException(String message, Throwable cause)
	{
		this(message, null, cause);
	}

	/**
	 * Constructs a new <code>SMEasyException</code> with specified detail message and error details.
	 *
	 * @param message the error message
	 * @param details context and native details of the error
	 */
	public SMEasyException(String message, ErrorDetails details)
	{
		this(message, details, null);
	}

	/**
	 * Constructs a new <code>SMEasyException</code> with specified detail message, error details and cause.
	 *
	 * @param message the error message
	 * @param details context and native details of the error
	 * @param cause   the exception or error that caused this exception to be thrown
	 */
	public SMEasyException(String message, ErrorDetails details, Throwable cause)
	{
		super(message, cause);
		this.details = details != null ? details : ErrorDetails.EMPTY;
	}

	/**
	 * Get the context and native details of the error.
	 *
	 * @return error details, never <code>null</code>
	 */
	public ErrorDetails getDetails()
	{
		return details;
	}

	/**
	 * Get the connector type.
	 *
	 * @return connector type or <code>null</code>
	 */
	public String getConnectorType()
	{
		return details.connectorType();
	}

	/**
	 * Get the connector name.
	 *
	 * @return connector name or <code>null</code>
	 */
	public String getConnectorName()
	{
		return details.connectorName();
	}

	/**
	 * Get the operation that failed.
	 *
	 * @return operation name or <code>null</code>
	 */
	public String getOperation()
	{
		return details.operation();
	}

	/**
	 * Get the item type involved.
	 *
	 * @return item type name or <code>null</code>
	 */
	public String getItemType()
	{
		return details.itemType();
	}

	/**
	 * Get the HTTP status code.
	 *
	 * @return HTTP status or <code>null</code>
	 */
	public Integer getHttpStatus()
	{
		return details.httpStatus();
	}

	/**
	 * Get the native error code.
	 *
	 * @return native code or <code>null</code>
	 */
	public String getNativeCode()
	{
		return details.nativeCode();
	}

	/**
	 * Get the native error message.
	 *
	 * @return native message or <code>null</code>
	 */
	public String getNativeMessage()
	{
		return details.nativeMessage();
	}

	/**
	 * Get the native error detail.
	 *
	 * @return native detail or <code>null</code>
	 */
	public String getNativeDetail()
	{
		return details.nativeDetail();
	}

	/**
	 * Check if the error is transient, so the operation could succeed if repeated. An operation is retried
	 * automatically only if the error is retryable <b>and</b> the operation is safe to repeat.
	 *
	 * @return <code>true</code> if the error is retryable
	 */
	public boolean isRetryable()
	{
		return false;
	}

	/**
	 * Get the bare message, without context and native details.
	 *
	 * @return the message given at construction
	 */
	public String getBaseMessage()
	{
		return super.getMessage();
	}

	/**
	 * Get the full message, including context and native details.
	 *
	 * @return formatted message
	 */
	@Override
	public String getMessage()
	{
		StringBuilder text = new StringBuilder();

		if (details.connectorType() != null || details.connectorName() != null)
		{
			text.append('[');
			if (details.connectorType() != null) text.append(details.connectorType());
			if (details.connectorName() != null) text.append(':').append(details.connectorName());
			text.append("] ");
		}

		if (details.operation() != null)
		{
			text.append(details.operation());
			if (details.itemType() != null) text.append(' ').append(details.itemType());
			text.append(": ");
		}
		else if (details.itemType() != null) text.append(details.itemType()).append(": ");

		if (details.httpStatus() != null) text.append(details.httpStatus()).append(' ');

		String message = super.getMessage();
		if (message != null) text.append(message);

		if (details.nativeMessage() != null && !details.nativeMessage().equals(message))
		{
			if (message != null) text.append(" – ");
			text.append(details.nativeMessage());
		}

		return text.toString().trim();
	}
}
