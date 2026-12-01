package org.smeasy.core.api.config;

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
import java.util.Objects;

/**
 * Automatic retry policy with exponential backoff. Retries happen only for retryable errors of operations that
 * are safe to repeat; a create is never retried automatically.
 *
 * @param maxAttempts    maximum number of attempts, including the first one (<code>1</code> = no retry)
 * @param initialBackoff delay before the first retry
 * @param multiplier     factor applied to the delay after each retry
 */
public record RetryPolicy(int maxAttempts, Duration initialBackoff, double multiplier)
{
	/**
	 * Validates the components and applies defaults.
	 *
	 * @param maxAttempts    maximum number of attempts, including the first one (<code>1</code> = no retry)
	 * @param initialBackoff delay before the first retry
	 * @param multiplier     factor applied to the delay after each retry
	 */
	public RetryPolicy
	{
		if (maxAttempts < 1) throw new IllegalArgumentException("maxAttempts must be at least 1: " + maxAttempts);
		Objects.requireNonNull(initialBackoff, "initialBackoff");
		if (initialBackoff.isNegative()) throw new IllegalArgumentException("initialBackoff must not be negative");
		if (multiplier < 1.0) throw new IllegalArgumentException("multiplier must be at least 1: " + multiplier);
	}

	/**
	 * Get a policy without retries.
	 *
	 * @return disabled policy
	 */
	public static RetryPolicy disabled()
	{
		return new RetryPolicy(1, Duration.ZERO, 1.0);
	}

	/**
	 * Get the default policy: 3 attempts, 500 ms initial backoff, multiplier 2.
	 *
	 * @return default policy
	 */
	public static RetryPolicy defaults()
	{
		return new RetryPolicy(3, Duration.ofMillis(500), 2.0);
	}

	/**
	 * Check if retries are enabled.
	 *
	 * @return <code>true</code> if more than one attempt is allowed
	 */
	public boolean isEnabled()
	{
		return maxAttempts > 1;
	}
}
