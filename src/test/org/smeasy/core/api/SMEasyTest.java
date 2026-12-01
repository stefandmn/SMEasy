package org.smeasy.core.api;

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
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.exception.ConnectorConfigException;
import org.smeasy.core.http.InvokeRequest;
import org.smeasy.core.spi.ConnectorRegistry;
import org.smeasy.core.spi.TestConnectorProvider;

import static org.junit.jupiter.api.Assertions.*;

class SMEasyTest
{
	private static ConnectorConfig config(String type)
	{
		return ConnectorConfig.builder().name("test").type(type).url("https://example.org").build();
	}

	@Test
	void findsProviderWithServiceLoader()
	{
		try (Connector connector = SMEasy.connect(config(TestConnectorProvider.TYPE)))
		{
			assertEquals(TestConnectorProvider.TYPE, connector.type());
			assertEquals("test", connector.name());
		}
	}

	@Test
	void explicitRegistry()
	{
		Connector connector = SMEasy.connect(config(TestConnectorProvider.TYPE), ConnectorRegistry.of(new TestConnectorProvider()));
		assertEquals("test", connector.name());
	}

	@Test
	void unknownType()
	{
		ConnectorConfigException e = assertThrows(ConnectorConfigException.class, () -> SMEasy.connect(config("unknown")));
		assertTrue(e.getMessage().contains("unknown"));
	}

	@Test
	void invokeRequestIsImmutable()
	{
		InvokeRequest request = InvokeRequest.postJson("/api/x/v1/sync/1", "{\"a\":1}").withHeader("X-Test", "1");

		assertEquals("POST", request.method());
		assertEquals("{\"a\":1}", request.bodyAsString());
		assertEquals(InvokeRequest.JSON, request.contentType());

		request.body()[0] = 'x';
		assertEquals("{\"a\":1}", request.bodyAsString());
		assertEquals(request, InvokeRequest.postJson("/api/x/v1/sync/1", "{\"a\":1}").withHeader("X-Test", "1"));
	}

	@Test
	void invokeRequestSerializesJsonObjects()
	{
		InvokeRequest request = InvokeRequest.postJson("/api/x/v1/sync", java.util.Map.of("a", 1));

		assertEquals("{\"a\":1}", request.bodyAsString());
		assertEquals(InvokeRequest.JSON, request.contentType());
	}
}
