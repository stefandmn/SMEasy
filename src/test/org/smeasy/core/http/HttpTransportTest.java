package org.smeasy.core.http;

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
import org.smeasy.core.api.config.RetryPolicy;
import org.smeasy.core.api.exception.AccessDeniedException;
import org.smeasy.core.api.exception.AuthenticationException;
import org.smeasy.core.api.exception.ConnectivityException;
import org.smeasy.core.api.exception.ConnectorTimeoutException;
import org.smeasy.core.api.exception.ServerException;
import org.smeasy.core.api.model.AttachmentContent;
import org.smeasy.core.http.*;
import org.smeasy.core.http.TestServer.Reply;
import org.smeasy.core.http.auth.AuthProviders;
import org.smeasy.core.http.auth.BasicAuthProvider;
import org.smeasy.core.http.errors.DefaultHttpErrorMapper;
import org.smeasy.core.spi.AuthProvider;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HttpTransportTest
{
	private TestServer server;
	private final List<Duration> sleeps = Collections.synchronizedList(new ArrayList<>());

	@BeforeEach
	void start() throws Exception
	{
		server = new TestServer();
	}

	@AfterEach
	void stop()
	{
		server.close();
	}

	private ConnectorConfig config(URI url, AuthConfig auth)
	{
		ConnectorConfig.Builder builder = ConnectorConfig.builder().name("pdi").type("snow").url(url)
				.timeout(Duration.ofSeconds(5)).retry(new RetryPolicy(3, Duration.ofMillis(10), 2.0));
		builder.auth(auth);

		return builder.build();
	}

	private HttpTransport transport(ConnectorConfig config, AuthProvider auth)
	{
		return new HttpTransport(HttpClients.create(config), config, auth,
				new DefaultHttpErrorMapper(config.type(), config.name()), sleeps::add);
	}

	private HttpTransport basic()
	{
		AuthConfig auth = AuthConfig.basic("admin", "secret");
		return transport(config(server.url(), auth), new BasicAuthProvider(auth));
	}

	@Test
	void getWithAuthenticationAndJson()
	{
		server.on("/api/now/table/incident", request -> Reply.json(200, "{\"result\":[{\"number\":\"INC0010001\"}]}"));

		HttpTransport transport = basic();
		HttpResult result = transport.execute(transport.call("GET", "/api/now/table/incident").build());

		assertEquals("INC0010001", result.json().path("result").path(0).path("number").asText());

		TestServer.Request request = server.requests("/api/now/table/incident").get(0);
		assertEquals("Basic YWRtaW46c2VjcmV0", request.header("Authorization"));
		assertEquals("application/json", request.header("Accept"));
	}

	@Test
	void queryParametersAreEncoded()
	{
		server.on("/api/now/table/incident", request -> Reply.json(200, "{}"));

		HttpTransport transport = basic();
		transport.execute(transport.call("GET", "api/now/table/incident")
				.query("sysparm_query", "active=true^short_descriptionLIKEprinter down")
				.query("sysparm_limit", 10)
				.query("skipped", null)
				.build());

		String query = server.requests("/api/now/table/incident").get(0).rawQuery();
		assertEquals("sysparm_query=active%3Dtrue%5Eshort_descriptionLIKEprinter%20down&sysparm_limit=10", query);
		assertTrue(URLDecoder.decode(query, StandardCharsets.UTF_8).contains("printer down"));
	}

	@Test
	void retriesIdempotentCallWithBackoff()
	{
		server.onSequence("/x", Reply.status(503), Reply.status(503), Reply.json(200, "{}"));

		HttpTransport transport = basic();
		assertTrue(transport.execute(transport.call("GET", "/x").build()).isSuccess());

		assertEquals(3, server.requests("/x").size());
		assertEquals(List.of(Duration.ofMillis(10), Duration.ofMillis(20)), sleeps);
	}

	@Test
	void stopsAfterMaxAttempts()
	{
		server.onSequence("/x", Reply.status(503));

		HttpTransport transport = basic();
		ServerException e = assertThrows(ServerException.class, () -> transport.execute(transport.call("GET", "/x").build()));

		assertTrue(e.isRetryable());
		assertEquals(3, server.requests("/x").size());
	}

	@Test
	void neverRetriesPost()
	{
		server.onSequence("/x", Reply.status(503), Reply.json(201, "{}"));

		HttpTransport transport = basic();
		assertThrows(ServerException.class, () -> transport.execute(transport.call("POST", "/x").body(HttpBody.ofJson("{}")).build()));

		assertEquals(1, server.requests("/x").size());
	}

	@Test
	void retryCanBeDisabledPerCall()
	{
		server.onSequence("/x", Reply.status(503), Reply.json(200, "{}"));

		HttpTransport transport = basic();
		assertThrows(ServerException.class, () -> transport.execute(transport.call("GET", "/x")
				.retryEnabled(false).build()));

		assertEquals(1, server.requests("/x").size());
	}

	@Test
	void rateLimitHonoursRetryAfter()
	{
		server.onSequence("/x", Reply.status(429).withHeader("Retry-After", "2"), Reply.json(200, "{}"));

		HttpTransport transport = basic();
		transport.execute(transport.call("GET", "/x").build());

		assertEquals(List.of(Duration.ofSeconds(2)), sleeps);
	}

	@Test
	void errorResponseIsMapped()
	{
		server.on("/api/now/table/incident", request -> Reply.json(403,
				"{\"error\":{\"message\":\"Operation Failed\",\"detail\":\"Data Policy Exception\"},\"status\":\"failure\"}"));

		HttpTransport transport = basic();
		AccessDeniedException e = assertThrows(AccessDeniedException.class, () -> transport.execute(
				transport.call("POST", "/api/now/table/incident").body(HttpBody.ofJson("{}")).context("create", "incident").build()));

		assertEquals("[snow:pdi] create incident: 403 Access denied – Operation Failed", e.getMessage());
		assertEquals("Data Policy Exception", e.getNativeDetail());
	}

	@Test
	void errorResponseCanBeReturned()
	{
		server.on("/x", request -> Reply.json(404, "{\"error\":{\"message\":\"No Record found\"}}"));

		HttpTransport transport = basic();
		HttpResult result = transport.execute(transport.call("GET", "/x").throwOnError(false).build());

		assertEquals(404, result.status());
		assertTrue(result.bodyAsString().contains("No Record found"));
	}

	@Test
	void timeout()
	{
		server.on("/slow", request -> Reply.json(200, "{}").delayed(1000));

		HttpTransport transport = basic();
		ConnectorTimeoutException e = assertThrows(ConnectorTimeoutException.class, () -> transport.execute(transport.call("GET", "/slow")
				.timeout(Duration.ofMillis(200)).retryEnabled(false).build()));

		assertTrue(e.isRetryable());
	}

	@Test
	void connectionRefused() throws Exception
	{
		int port;
		try (ServerSocket socket = new ServerSocket(0))
		{
			port = socket.getLocalPort();
		}

		ConnectorConfig config = config(URI.create("http://127.0.0.1:" + port), null);
		HttpTransport transport = transport(config, null);

		ConnectivityException e = assertThrows(ConnectivityException.class, () -> transport.execute(transport.call("GET", "/x").build()));
		assertEquals("snow", e.getConnectorType());
		assertEquals(3, sleeps.size() + 1);
	}

	@Test
	void bearerTokenIsRenewedOnceOn401()
	{
		server.onSequence("/oauth_token.do",
				Reply.json(200, "{\"access_token\":\"t1\",\"token_type\":\"Bearer\",\"expires_in\":1799}"),
				Reply.json(200, "{\"access_token\":\"t2\",\"token_type\":\"Bearer\",\"expires_in\":1799}"));
		server.on("/x", request -> "Bearer t2".equals(request.header("Authorization")) ? Reply.json(200, "{}") : Reply.status(401));

		ConnectorConfig config = config(server.url(), AuthConfig.oauthClientCredentials(null, "client", "secret", null));
		HttpTransport anonymous = transport(config, null);
		HttpTransport transport = anonymous.withAuth(AuthProviders.create(config, anonymous, "/oauth_token.do", null));

		assertTrue(transport.execute(transport.call("POST", "/x").body(HttpBody.ofJson("{}")).build()).isSuccess());
		assertEquals(2, server.requests("/oauth_token.do").size());
		assertEquals(2, server.requests("/x").size());
	}

	@Test
	void persistent401IsAuthenticationError()
	{
		server.on("/oauth_token.do", request -> Reply.json(200, "{\"access_token\":\"t\",\"expires_in\":1799}"));
		server.on("/x", request -> Reply.status(401));

		ConnectorConfig config = config(server.url(), AuthConfig.oauthClientCredentials(null, "client", "secret", null));
		HttpTransport anonymous = transport(config, null);
		HttpTransport transport = anonymous.withAuth(AuthProviders.create(config, anonymous, "/oauth_token.do", null));

		assertThrows(AuthenticationException.class, () -> transport.execute(transport.call("GET", "/x").build()));
		assertEquals(2, server.requests("/x").size());
	}

	@Test
	void uploadsStreamAndDownloadsStream() throws Exception
	{
		server.on("/upload", request -> Reply.json(201, "{\"size\":" + request.body().length + "}"));
		server.on("/download", request -> new Reply(200, java.util.Map.of("Content-Type", "text/plain"), "hello".getBytes(StandardCharsets.UTF_8), 0));

		HttpTransport transport = basic();
		byte[] data = new byte[100_000];
		AttachmentContent content = AttachmentContent.ofStream(new ByteArrayInputStream(data), data.length, "application/octet-stream");

		HttpResult upload = transport.execute(transport.call("POST", "/upload").body(HttpBody.ofContent(content, null)).build());
		assertEquals(100_000, upload.json().path("size").asInt());

		TestServer.Request request = server.requests("/upload").get(0);
		assertEquals("application/octet-stream", request.header("Content-Type"));
		assertEquals("100000", request.header("Content-Length"));

		try (HttpStreamResult download = transport.executeStream(transport.call("GET", "/download").build()); InputStream in = download.body())
		{
			assertEquals("hello", new String(in.readAllBytes(), StandardCharsets.UTF_8));
		}
	}

	@Test
	void oneShotBodyIsNotRetried()
	{
		server.onSequence("/x", Reply.status(503), Reply.json(200, "{}"));

		HttpTransport transport = basic();
		AttachmentContent content = AttachmentContent.ofStream(new ByteArrayInputStream(new byte[3]), 3, null);

		assertThrows(ServerException.class, () -> transport.execute(transport.call("PUT", "/x").body(HttpBody.ofContent(content, null)).build()));
		assertEquals(1, server.requests("/x").size());
	}

	@Test
	void callBuilderDefaults()
	{
		HttpCall get = HttpCall.builder("get", URI.create("https://x.service-now.com/"), "/api").build();
		HttpCall post = HttpCall.builder("POST", URI.create("https://x.service-now.com"), "api").build();

		assertEquals("GET", get.method());
		assertEquals(URI.create("https://x.service-now.com/api"), get.uri());
		assertTrue(get.isRetryable());
		assertFalse(post.isRetryable());
		assertFalse(get.toString().contains("?"));
		assertNotNull(HttpClient.newHttpClient());
	}
}
