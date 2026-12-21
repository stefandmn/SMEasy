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
import org.smeasy.core.api.config.ConfigMapper;
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.config.TlsConfig;
import org.smeasy.core.api.exception.ConnectorConfigException;
import org.smeasy.core.spi.SecretResolver;

import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link HttpClients}: TLS with trust certificates given in memory.
 */
class HttpClientsTest
{
	@Test
	void trustCertificatesInMemory() throws Exception
	{
		String pem = pem(authority());
		ConnectorConfig config = ConnectorConfig.builder().name("t").type("snow").url("https://example.com")
				.tls(new TlsConfig(null, null, List.of(), pem)).build();
		assertNotNull(HttpClients.create(config));
		assertTrue(config.tls().toString().contains("trustCertificates=set"));
		assertFalse(config.tls().toString().contains("BEGIN CERTIFICATE"));

		ConnectorConfig mapped = ConfigMapper.fromMap(Map.of("name", "t", "type", "snow", "url", "https://example.com", "tls.certificates", pem), SecretResolver.defaults());
		assertEquals(pem.trim(), mapped.tls().trustCertificates(), "the values of a configuration are trimmed");
		assertNull(new TlsConfig(null, null, null).trustCertificates());
	}

	@Test
	void invalidTrustCertificates()
	{
		ConnectorConfig config = ConnectorConfig.builder().name("t").type("snow").url("https://example.com")
				.tls(new TlsConfig(null, null, List.of(), "-----BEGIN CERTIFICATE-----\nnot base64\n-----END CERTIFICATE-----\n")).build();
		assertThrows(ConnectorConfigException.class, () -> HttpClients.create(config));
	}

	private static X509Certificate authority() throws Exception
	{
		TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
		factory.init((KeyStore) null);
		for (TrustManager manager : factory.getTrustManagers())
		{
			if (manager instanceof X509TrustManager) return ((X509TrustManager) manager).getAcceptedIssuers()[0];
		}
		throw new IllegalStateException("no JVM authority");
	}

	private static String pem(X509Certificate certificate) throws Exception
	{
		return "-----BEGIN CERTIFICATE-----\n" + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(certificate.getEncoded())
				+ "\n-----END CERTIFICATE-----\n";
	}
}
