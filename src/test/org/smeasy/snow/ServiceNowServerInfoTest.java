package org.smeasy.snow;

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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.smeasy.core.api.SMEasy;
import org.smeasy.core.api.config.AuthConfig;
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.config.RetryPolicy;
import org.smeasy.core.http.InvokeRequest;
import org.smeasy.core.http.TestServer.Reply;
import org.smeasy.core.http.TestServer;

import java.io.InputStream;
import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Server information of ServiceNow: system properties (Table API) and <code>xmlstats.do</code> through a UI
 * session; the xmlstats document is an anonymized extract of a PDI response.
 */
class ServiceNowServerInfoTest
{
	private static final String PROPERTIES = "{\"result\":[{\"name\":\"glide.war\",\"value\":\"glide-brazil-08-25-2026__patch2-10-22-2026_11-03-2026_2245.zip\"},"
			+ "{\"name\":\"glide.installation.name\",\"value\":\"Demo Server\"},{\"name\":\"glide.product.description\",\"value\":\"Service Management\"}]}";

	private TestServer server;

	@BeforeEach
	void start() throws Exception
	{
		server = new TestServer();
		server.on("/api/now/table/sys_properties", request -> Reply.json(200, PROPERTIES));
		server.on("/login.do", request -> Reply.status(302).withHeader("Set-Cookie", "JSESSIONID=s1; Path=/; HttpOnly").withHeader("Location", "/navpage.do"));
		server.on("/logout.do", request -> Reply.status(302));
		byte[] xml;
		try (InputStream in = getClass().getResourceAsStream("/snow/xmlstats.xml"))
		{
			xml = in.readAllBytes();
		}
		server.on("/xmlstats.do", request -> "JSESSIONID=s1".equals(request.header("Cookie"))
				? new Reply(200, Map.of("Content-Type", "text/xml"), xml, 0) : Reply.status(302).withHeader("Location", "logout_redirect.do"));
	}

	@AfterEach
	void stop()
	{
		server.close();
	}

	private ServiceNowConnector connector(AuthConfig auth)
	{
		return ServiceNowConnector.create(ConnectorConfig.builder().name("pdi").type("snow").url(server.url()).auth(auth)
				.timeout(Duration.ofSeconds(5)).retry(RetryPolicy.disabled()).build());
	}

	@Test
	void basicAuthenticationReadsPropertiesAndXmlstats()
	{
		SMEasy.ServerInfo info;
		try (ServiceNowConnector connector = connector(AuthConfig.basic("admin", "pw")))
		{
			info = connector.info();
		}

		assertEquals("ServiceNow", info.product());
		assertEquals("Brazil", info.version());
		assertEquals("glide-brazil-08-25-2026__patch2-10-22-2026", info.build());
		assertEquals("MariaDB", info.database(), "engine, not the JDBC product name");
		assertEquals("10.4.20-MariaDB-log", info.databaseVersion());
		assertEquals("Demo Server", info.details().get("glide.installation.name"));
		assertEquals("Apache Tomcat/9.0.115", info.details().get("servlet.info"));
		assertEquals("5760fefd642", info.details().get("build"), "first occurrence");
		assertFalse(info.details().containsKey("db.user_name"));

		String login = server.requests("/login.do").get(0).bodyText();
		assertTrue(login.contains("user_name=admin") && login.contains("user_password=pw") && login.contains("sys_action=sysverb_login"), login);
		assertEquals(1, server.requests("/logout.do").size(), "the UI session is closed");
	}

	@Test
	void withoutAdminRoleOrBasicAuthenticationOnlyProperties()
	{
		server.on("/xmlstats.do", request -> Reply.status(302).withHeader("Location", "logout_redirect.do"));
		try (ServiceNowConnector connector = connector(AuthConfig.basic("user", "pw")))
		{
			SMEasy.ServerInfo info = connector.info();
			assertEquals("Brazil", info.version(), "release taken from glide.war");
			assertEquals("glide-brazil-08-25-2026__patch2-10-22-2026_11-03-2026_2245", info.build());
			assertNull(info.database());
			assertTrue(info.details().get("xmlstats").contains("admin role"), info.details().toString());
		}

		server.on("/oauth_token.do", request -> Reply.json(200, "{\"access_token\":\"t\",\"token_type\":\"Bearer\",\"expires_in\":1800}"));
		try (ServiceNowConnector connector = connector(AuthConfig.oauthClientCredentials(null, "c", "s", null)))
		{
			SMEasy.ServerInfo info = connector.info();
			assertEquals("not read (needs basic authentication)", info.details().get("xmlstats"));
		}
	}

	@Test
	void invokeWithoutAuthentication()
	{
		server.on("/api/x_app/v1/public", request -> Reply.json(200, "{\"ok\":true}"));

		try (ServiceNowConnector connector = connector(AuthConfig.none()))
		{
			assertEquals(200, connector.invoke(InvokeRequest.postJson("/api/x_app/v1/public", "{}")).status());
		}

		assertNull(server.requests("/api/x_app/v1/public").get(0).header("Authorization"));
	}
}
