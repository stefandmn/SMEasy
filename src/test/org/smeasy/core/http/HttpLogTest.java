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

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link HttpLog}: the texts of the HTTP calls for the logs never hold a secret.
 */
class HttpLogTest
{
	private static final String JWT = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJhZG1pbiJ9.c2lnbmF0dXJl";

	@Test
	void urlDecodedAndMasked()
	{
		assertEquals("https://x.service-now.com/api/now/table/incident?sysparm_query=active=true^ORDERBYsys_id&sysparm_limit=10",
				HttpLog.url(URI.create("https://x.service-now.com/api/now/table/incident?sysparm_query=active%3Dtrue%5EORDERBYsys_id&sysparm_limit=10")));
		assertEquals("https://x/oauth?client_id=a&client_secret=****", HttpLog.url(URI.create("https://x/oauth?client_id=a&client_secret=s3cr3t")));
		assertEquals("https://x/api/now/table/incident", HttpLog.url(URI.create("https://x/api/now/table/incident")));
	}

	@Test
	void headersMasked()
	{
		Map<String, List<String>> headers = new LinkedHashMap<>();
		headers.put("Authorization", Collections.singletonList("Basic YWRtaW46c2VjcmV0"));
		headers.put("Cookie", Collections.singletonList("JSESSIONID=abc"));
		headers.put("X-UserToken", Collections.singletonList("123"));
		headers.put("Content-Type", Collections.singletonList("application/json"));
		headers.put("Accept", Arrays.asList("application/json", "text/plain"));

		String text = HttpLog.headers(headers);
		assertTrue(text.contains("Authorization=Basic ****"), text);
		assertTrue(text.contains("Cookie=****") && text.contains("X-UserToken=****"), text);
		assertTrue(text.contains("Content-Type=application/json") && text.contains("Accept=application/json, text/plain"), text);
		assertFalse(text.contains("YWRtaW46") || text.contains("abc") || text.contains("123"), text);
		assertEquals("AR-JWT ****", HttpLog.header("Authorization", "AR-JWT " + JWT));
	}

	@Test
	void bodiesMasked()
	{
		String json = "{\"username\":\"admin\",\"password\":\"p\\\"w\",\"access_token\":\"abc\",\"refresh_token\":\"def\",\"expires_in\":1799}";
		String text = HttpLog.body(json.getBytes(StandardCharsets.UTF_8), -1, "application/json");
		assertEquals("{\"username\":\"admin\",\"password\":\"****\",\"access_token\":\"****\",\"refresh_token\":\"****\",\"expires_in\":1799}", text);

		String form = "grant_type=password&username=admin&password=secret&client_id=c&client_secret=s";
		assertEquals("grant_type=password&username=admin&password=****&client_id=c&client_secret=****",
				HttpLog.body(form.getBytes(StandardCharsets.UTF_8), -1, HttpBody.FORM));

		assertEquals("<login><user>a</user><password>****</password></login>",
				HttpLog.body("<login><user>a</user><password>x</password></login>".getBytes(StandardCharsets.UTF_8), -1, "text/xml"));
		assertEquals("****", HttpLog.body(JWT.getBytes(StandardCharsets.UTF_8), -1, "text/plain"), "the AR-JWT token of a Helix login");

		assertEquals("[2048 bytes, application/pdf]", HttpLog.body(new byte[10], 2048, "application/pdf"));
		assertEquals("[empty]", HttpLog.body(new byte[0], 0, "application/json"));
		assertEquals("[stream, not shown]", HttpLog.body(null, -1, null));

		byte[] big = new byte[HttpLog.MAX_BODY + 500];
		Arrays.fill(big, (byte) 'a');
		assertTrue(HttpLog.body(big, big.length, "text/plain").endsWith("... [" + big.length + " bytes in all]"));
	}
}
