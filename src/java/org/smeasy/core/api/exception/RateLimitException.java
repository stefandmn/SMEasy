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

import java.time.Duration;

/**
 * Thrown when the platform rejects the request because of rate limiting (HTTP 429). Retryable after
 * {@link #getRetryAfter()}.
 */
public class RateLimitException extends SMEasyException
{
	@java.io.Serial
	private static final long serialVersionUID = 1L;

	/** Delay requested by the server. */
	private final Duration retryAfter;

	/**
	 * Constructs a new <code>RateLimitException</code> with specified detail message.
	 *
	 * @param message the error message
	 */
	public RateLimitException(String message)
	{
		this(message, null, null, null);
	}

	/**
	 * Constructs a new <code>RateLimitException</code> with all information.
	 *
	 * @param message    the error message
	 * @param details    context and native details of the error
	 * @param retryAfter delay requested by the server (<code>Retry-After</code>), <code>null</code> if not given
	 * @param cause      the exception or error that caused this exception to be thrown
	 */
	public RateLimitException(String message, ErrorDetails details, Duration retryAfter, Throwable cause)
	{
		super(message, details, cause);
		this.retryAfter = retryAfter;
	}

	/**
	 * Get the delay requested by the server before retrying.
	 *
	 * @return delay or <code>null</code> if not given
	 */
	public Duration getRetryAfter()
	{
		return retryAfter;
	}

	/**
	 * Rate limiting is transient.
	 *
	 * @return <code>true</code>
	 */
	@Override
	public boolean isRetryable()
	{
		return true;
	}
}
