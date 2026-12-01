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

import org.junit.jupiter.api.Test;
import org.smeasy.core.api.exception.*;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class SMEasyExceptionTest
{
	@Test
	void messageFormat()
	{
		ErrorDetails details = ErrorDetails.builder().connectorType("snow").connectorName("pdi").operation("create")
				.itemType("incident").httpStatus(403).nativeMessage("User Not Authorized").build();

		AccessDeniedException e = new AccessDeniedException("Access denied", details);

		assertEquals("[snow:pdi] create incident: 403 Access denied – User Not Authorized", e.getMessage());
		assertEquals("Access denied", e.getBaseMessage());
		assertEquals(403, e.getHttpStatus());
	}

	@Test
	void messageWithoutDetails()
	{
		assertEquals("Boom", new SMEasyException("Boom").getMessage());
	}

	@Test
	void retryableCategories()
	{
		assertTrue(new ConnectivityException("x").isRetryable());
		assertTrue(new ConnectorTimeoutException("x").isRetryable());
		assertTrue(new RateLimitException("x", null, Duration.ofSeconds(5), null).isRetryable());
		assertTrue(new ServerException("x", ErrorDetails.builder().httpStatus(503).build()).isRetryable());
		assertFalse(new ServerException("x", ErrorDetails.builder().httpStatus(500).build()).isRetryable());
		assertFalse(new ValidationException("x", null).isRetryable());
		assertFalse(new AuthenticationException("x").isRetryable());
	}

	@Test
	void hierarchy()
	{
		assertInstanceOf(NotFoundException.class, new ItemNotFoundException("x"));
		assertInstanceOf(NotFoundException.class, new ItemTypeNotFoundException("x"));
		assertInstanceOf(RuntimeException.class, new SMEasyException("x"));
	}
}
