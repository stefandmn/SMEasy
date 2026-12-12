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

import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.config.ProxyConfig;
import org.smeasy.core.api.config.TlsConfig;
import org.smeasy.core.api.exception.ConnectorConfigException;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.Authenticator;
import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Collection;

/**
 * Creates JDK HTTP clients from a connector configuration: connect timeout, TLS trust store and protocols, proxy.
 * Redirects are never followed. One client should be created per connector and shared by its transports.
 */
public final class HttpClients
{
	private HttpClients()
	{
        //nothing to do here
	}

	/**
	 * Create an HTTP client.
	 *
	 * @param config connector configuration
	 * @return new HTTP client
	 * @throws ConnectorConfigException if the TLS or proxy configuration is invalid
	 */
	public static HttpClient create(ConnectorConfig config)
	{
		HttpClient.Builder builder = HttpClient.newBuilder().connectTimeout(config.timeout()).followRedirects(HttpClient.Redirect.NEVER);

		if (config.tls() != null) configureTls(builder, config.tls());
		if (config.proxy() != null) configureProxy(builder, config.proxy());

		return builder.build();
	}

	private static void configureTls(HttpClient.Builder builder, TlsConfig tls)
	{
		try
		{
			SSLContext context = SSLContext.getDefault();

			if (tls.trustStore() != null || tls.trustCertificates() != null)
			{
				KeyStore store = trustStore(tls);
				TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
				factory.init(store);

				context = SSLContext.getInstance("TLS");
				context.init(null, factory.getTrustManagers(), null);
			}

			builder.sslContext(context);

			if (!tls.protocols().isEmpty())
			{
				SSLParameters parameters = context.getDefaultSSLParameters();
				parameters.setProtocols(tls.protocols().toArray(String[]::new));
				builder.sslParameters(parameters);
			}
		}
		catch (IOException | GeneralSecurityException e)
		{
			throw new ConnectorConfigException("Invalid TLS configuration (trust store " + tls.trustStore() + "): " + e.getMessage(), null, e);
		}
	}

	/**
	 * The trusted certificates: the trust store, else the certificate authorities of the JVM, plus the trust
	 * certificates of the configuration (in memory, no file).
	 */
	private static KeyStore trustStore(TlsConfig tls) throws IOException, GeneralSecurityException
	{
		KeyStore store;
		if (tls.trustStore() != null)
		{
			char[] password = tls.trustStorePassword() != null ? tls.trustStorePassword().toCharArray() : null;
			store = KeyStore.getInstance(tls.trustStore().toFile(), password);
		}
		else
		{
			store = KeyStore.getInstance(KeyStore.getDefaultType());
			store.load(null, null);
			TrustManagerFactory jvm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
			jvm.init((KeyStore) null);
			int index = 0;
			for (TrustManager manager : jvm.getTrustManagers())
			{
				if (!(manager instanceof X509TrustManager)) continue;
				for (X509Certificate authority : ((X509TrustManager) manager).getAcceptedIssuers())
				{
					store.setCertificateEntry("jvm-" + index++, authority);
				}
			}
		}
		if (tls.trustCertificates() != null)
		{
			CertificateFactory factory = CertificateFactory.getInstance("X.509");
			Collection<? extends Certificate> certificates = factory.generateCertificates(
					new ByteArrayInputStream(tls.trustCertificates().getBytes(StandardCharsets.US_ASCII)));
			if (certificates.isEmpty()) throw new CertificateException("no certificate in the trust certificates");
			int index = 0;
			for (Certificate certificate : certificates)
			{
				store.setCertificateEntry("trusted-" + index++, certificate);
			}
		}
		return store;
	}

	private static void configureProxy(HttpClient.Builder builder, ProxyConfig proxy)
	{
		if (!"http".equalsIgnoreCase(proxy.type()))
		{
			throw new ConnectorConfigException("Unsupported proxy type '" + proxy.type() + "': only http proxies are supported");
		}

		builder.proxy(ProxySelector.of(new InetSocketAddress(proxy.host(), proxy.port())));

		if (proxy.username() != null)
		{
			char[] password = proxy.password() != null ? proxy.password().toCharArray() : new char[0];

			builder.authenticator(new Authenticator()
			{
				@Override
				protected PasswordAuthentication getPasswordAuthentication()
				{
					return getRequestorType() == RequestorType.PROXY ? new PasswordAuthentication(proxy.username(), password) : null;
				}
			});
		}
	}
}
