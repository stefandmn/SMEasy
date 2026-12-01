package org.smeasy.core.http.auth;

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
import org.smeasy.core.api.config.AuthConfig;
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.exception.AuthenticationException;
import org.smeasy.core.api.exception.ConnectorConfigException;
import org.smeasy.core.http.HttpClients;
import org.smeasy.core.http.HttpTransport;
import org.smeasy.core.http.TestServer.Reply;
import org.smeasy.core.http.TestServer;
import org.smeasy.core.http.auth.*;
import org.smeasy.core.http.errors.DefaultHttpErrorMapper;
import org.smeasy.core.spi.AccessToken;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class TokenProviderTest
{
	/** Clock that tests can move forward. */
	static final class MutableClock extends Clock
	{
		private Instant now = Instant.parse("2026-11-29T12:00:00Z");

		void advance(Duration duration)
		{
			now = now.plus(duration);
		}

		@Override
		public ZoneId getZone()
		{
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone)
		{
			return this;
		}

		@Override
		public Instant instant()
		{
			return now;
		}
	}

	private TestServer server;
	private ConnectorConfig config;
	private HttpTransport transport;
	private final MutableClock clock = new MutableClock();

	@BeforeEach
	void start() throws Exception
	{
		server = new TestServer();
		config = ConnectorConfig.builder().name("pdi").type("snow").url(server.url()).build();
		transport = new HttpTransport(HttpClients.create(config), config, null, new DefaultHttpErrorMapper("snow", "pdi"));
	}

	@AfterEach
	void stop()
	{
		server.close();
	}

	private OAuthTokenEndpoint endpoint()
	{
		return new OAuthTokenEndpoint(transport, URI.create(server.url() + "/oauth_token.do"), clock);
	}

	@Test
	void clientCredentialsTokenIsCachedAndRenewedBeforeExpiry()
	{
		server.onSequence("/oauth_token.do",
				Reply.json(200, "{\"access_token\":\"t1\",\"token_type\":\"Bearer\",\"expires_in\":120}"),
				Reply.json(200, "{\"access_token\":\"t2\",\"token_type\":\"Bearer\",\"expires_in\":120}"));

		ClientCredentialsTokenProvider provider = new ClientCredentialsTokenProvider(endpoint(),
				AuthConfig.oauthClientCredentials(null, "client", "s3cret", null), new InMemoryTokenStore(), "pdi:client", null, clock);

		assertEquals("t1", provider.token().value());
		assertEquals("t1", provider.token().value());
		assertEquals(1, server.requests("/oauth_token.do").size());

		TestServer.Request request = server.requests("/oauth_token.do").get(0);
		assertEquals("application/x-www-form-urlencoded", request.header("Content-Type"));
		assertEquals("grant_type=client_credentials&client_id=client&client_secret=s3cret", request.bodyText());

		clock.advance(Duration.ofSeconds(61));
		assertEquals("t2", provider.token().value());
	}

	@Test
	void oauthErrorBecomesAuthenticationException()
	{
		server.on("/oauth_token.do", request -> Reply.json(401, "{\"error\":\"invalid_client\",\"error_description\":\"Client authentication failed\"}"));

		ClientCredentialsTokenProvider provider = new ClientCredentialsTokenProvider(endpoint(),
				AuthConfig.oauthClientCredentials(null, "client", "wrong", null), new InMemoryTokenStore(), "k", null, clock);

		AuthenticationException e = assertThrows(AuthenticationException.class, provider::token);
		assertEquals("invalid_client", e.getNativeCode());
		assertEquals("Client authentication failed", e.getNativeMessage());
		assertEquals(401, e.getHttpStatus());
	}

	@Test
	void passwordGrantUsesRefreshTokenThenFallsBackToPassword()
	{
		server.on("/oauth_token.do", request -> {
			String body = request.bodyText();
			if (body.contains("grant_type=password")) return Reply.json(200, "{\"access_token\":\"p\",\"refresh_token\":\"r1\",\"expires_in\":120}");
			if (body.contains("refresh_token=r1") && !body.contains("expired")) return Reply.json(200, "{\"access_token\":\"refreshed\",\"expires_in\":120}");
			return Reply.json(401, "{\"error\":\"invalid_grant\"}");
		});

		PasswordTokenProvider provider = new PasswordTokenProvider(endpoint(),
				AuthConfig.oauthPassword(null, "client", "secret", "integration", "pw", null), new InMemoryTokenStore(), "k", null, clock);

		assertEquals("p", provider.token().value());

		clock.advance(Duration.ofSeconds(100));
		AccessToken refreshed = provider.token();
		assertEquals("refreshed", refreshed.value());
		assertEquals("r1", refreshed.refreshToken());
		assertTrue(server.requests("/oauth_token.do").get(1).bodyText().startsWith("grant_type=refresh_token"));

		server.on("/oauth_token.do", request -> request.bodyText().contains("grant_type=password")
				? Reply.json(200, "{\"access_token\":\"p2\",\"expires_in\":120}") : Reply.json(401, "{\"error\":\"invalid_grant\"}"));
		clock.advance(Duration.ofSeconds(100));
		assertEquals("p2", provider.token().value());
	}

	@Test
	void invalidateForcesNewToken()
	{
		server.onSequence("/oauth_token.do", Reply.json(200, "{\"access_token\":\"t1\"}"), Reply.json(200, "{\"access_token\":\"t2\"}"));

		ClientCredentialsTokenProvider provider = new ClientCredentialsTokenProvider(endpoint(),
				AuthConfig.oauthClientCredentials(null, "client", "s", null), new InMemoryTokenStore(), "k", null, clock);

		assertEquals("t1", provider.token().value());
		provider.invalidate();
		assertEquals("t2", provider.token().value());
	}

	@Test
	void tokenUrlResolution()
	{
		ConnectorConfig sn = ConnectorConfig.builder().name("pdi").type("snow").url("https://x.service-now.com/").build();

		assertEquals(URI.create("https://x.service-now.com/oauth_token.do"), AuthProviders.tokenUrl(sn, null, "/oauth_token.do"));
		assertEquals(URI.create("https://idp.example.org/token"), AuthProviders.tokenUrl(sn, "https://idp.example.org/token", "/oauth_token.do"));
		assertThrows(ConnectorConfigException.class, () -> AuthProviders.tokenUrl(sn, null, null));
		assertThrows(ConnectorConfigException.class, () -> AuthProviders.create(sn, transport, "/oauth_token.do", null));
	}

	@Test
	void tokenStoreAndMasking()
	{
		InMemoryTokenStore store = new InMemoryTokenStore();
		AccessToken token = new AccessToken("secret-token", null, null, "secret-refresh");

		store.put("k", token);
		assertEquals(token, store.get("k").orElseThrow());
		store.remove("k");
		assertTrue(store.get("k").isEmpty());

		assertEquals("Bearer", token.type());
		assertFalse(token.toString().contains("secret"));
	}
}
