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

import org.junit.jupiter.api.Test;
import org.smeasy.core.api.config.*;
import org.smeasy.core.api.exception.ConnectorConfigException;
import org.smeasy.core.spi.SecretResolver;

import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ConfigMapperTest
{
	@Test
	void mapsKnownKeysAndExtras()
	{
		System.setProperty("smeasy.test.secret", "s3cret");

		ConnectorConfig config = ConfigMapper.fromMap(Map.of(
				"name", "pdi",
				"type", "snow",
				"url", "https://example.service-now.com",
				"auth.type", "oauth_client_credentials",
				"client.id", "abc",
				"client.secret", "${sys:smeasy.test.secret}",
				"timeout.seconds", "10",
				"page.size", "50",
				"number.field", "number",
				"service.pid", "org.smeasy.snow.pdi"), SecretResolver.defaults());

		assertEquals("pdi", config.name());
		assertEquals(Duration.ofSeconds(10), config.timeout());
		assertEquals(50, config.pageSize());
		assertEquals(Map.of("number.field", "number"), config.extra());

		AuthConfig auth = config.auth();
		assertEquals(AuthConfig.Type.OAUTH_CLIENT_CREDENTIALS, auth.type());
		assertEquals("s3cret", auth.clientSecret());
		assertFalse(auth.toString().contains("s3cret"));
	}

	@Test
	void noAuthentication()
	{
		ConnectorConfig config = ConfigMapper.fromMap(Map.of("name", "pdi", "type", "snow", "url", "https://example.service-now.com",
				"auth.type", "none"), SecretResolver.defaults());

		assertEquals(AuthConfig.Type.NONE, config.auth().type());
		assertEquals(AuthConfig.none(), config.auth());
	}

	@Test
	void missingRequiredKey()
	{
		ConnectorConfigException e = assertThrows(ConnectorConfigException.class,
				() -> ConfigMapper.fromMap(Map.of("name", "pdi", "type", "snow"), SecretResolver.defaults()));

		assertTrue(e.getMessage().contains("'url'"));
	}

	@Test
	void unresolvedSecret()
	{
		assertThrows(ConnectorConfigException.class,
				() -> SecretResolver.defaults().resolve("${sys:smeasy.test.missing.property}"));
	}

	@Test
	void invalidNumber()
	{
		assertThrows(ConnectorConfigException.class, () -> ConfigMapper.fromMap(Map.of("name", "pdi", "type", "snow",
				"url", "https://x", "page.size", "many"), SecretResolver.defaults()));
	}

	@Test
	void secretsAreMasked()
	{
		assertFalse(AuthConfig.basic("admin", "pw").toString().contains("pw"));
		assertFalse(new ProxyConfig("http", "proxy", 8080, "u", "pw").toString().contains("pw"));
	}
}
