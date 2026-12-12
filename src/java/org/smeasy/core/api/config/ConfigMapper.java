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

import org.smeasy.core.api.exception.ConnectorConfigException;
import org.smeasy.core.spi.SecretResolver;

import java.io.IOException;
import java.io.Reader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Dictionary;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * Builds a {@link ConnectorConfig} from a properties file, a map or a dictionary (OSGi Config Admin). Every value
 * passes through a {@link SecretResolver}, so secrets can be given as references like <code>${env:NAME}</code>.
 * <p>
 * Recognized keys:
 *
 * <table border="1">
 * 	<caption>Configuration keys</caption>
 * 	<tr><td><b>name, type, url</b></td><td>connector name, connector type (<code>snow</code>, <code>helix</code>), base URL (required)</td></tr>
 * 	<tr><td><b>auth.type</b></td><td><code>none</code>, <code>basic</code>, <code>oauth_client_credentials</code> or <code>oauth_password</code></td></tr>
 * 	<tr><td><b>username, password</b></td><td>credentials for <code>basic</code> and <code>oauth_password</code></td></tr>
 * 	<tr><td><b>client.id, client.secret, token.url, scope</b></td><td>OAuth settings</td></tr>
 * 	<tr><td><b>timeout.seconds</b></td><td>default timeout of one call</td></tr>
 * 	<tr><td><b>page.size, page.max</b></td><td>default and maximum page size</td></tr>
 * 	<tr><td><b>retry.max.attempts, retry.initial.backoff.ms, retry.multiplier</b></td><td>retry policy</td></tr>
 * 	<tr><td><b>tls.truststore, tls.truststore.password, tls.protocols</b></td><td>TLS settings (protocols comma separated)</td></tr>
 * 	<tr><td><b>tls.certificates</b></td><td>certificates trusted besides the trust store or the JVM default (PEM text)</td></tr>
 * 	<tr><td><b>proxy.type, proxy.host, proxy.port, proxy.username, proxy.password</b></td><td>proxy settings</td></tr>
 * </table>
 * <p>
 * Any other key is passed to the adapter in {@link ConnectorConfig#extra()}.
 */
public final class ConfigMapper
{
	private static final Set<String> KNOWN_KEYS = Set.of("name", "type", "url", "auth.type", "username", "password",
			"client.id", "client.secret", "token.url", "scope", "timeout.seconds", "page.size", "page.max",
			"retry.max.attempts", "retry.initial.backoff.ms", "retry.multiplier", "tls.truststore",
			"tls.truststore.password", "tls.protocols", "tls.certificates", "proxy.type", "proxy.host", "proxy.port", "proxy.username",
			"proxy.password");

	/** OSGi Config Admin properties that are not connector settings. */
	private static final Set<String> IGNORED_KEYS = Set.of("service.pid", "service.factoryPid", "felix.fileinstall.filename");

	private ConfigMapper()
	{
	}

	/**
	 * Read a configuration from a properties file, resolving secrets with {@link SecretResolver#defaults()}.
	 *
	 * @param file properties file (UTF-8)
	 * @return connector configuration
	 * @throws ConnectorConfigException if the file cannot be read or the configuration is invalid
	 */
	public static ConnectorConfig fromProperties(Path file)
	{
		return fromProperties(file, SecretResolver.defaults());
	}

	/**
	 * Read a configuration from a properties file.
	 *
	 * @param file     properties file (UTF-8)
	 * @param resolver secret resolver
	 * @return connector configuration
	 * @throws ConnectorConfigException if the file cannot be read or the configuration is invalid
	 */
	public static ConnectorConfig fromProperties(Path file, SecretResolver resolver)
	{
		Properties properties = new Properties();

		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8))
		{
			properties.load(reader);
		}
		catch (IOException e)
		{
			throw new ConnectorConfigException("Cannot read connector configuration file " + file, null, e);
		}

		return fromProperties(properties, resolver);
	}

	/**
	 * Build a configuration from properties.
	 *
	 * @param properties configuration properties
	 * @param resolver   secret resolver
	 * @return connector configuration
	 * @throws ConnectorConfigException if the configuration is invalid
	 */
	public static ConnectorConfig fromProperties(Properties properties, SecretResolver resolver)
	{
		Map<String, Object> map = new LinkedHashMap<>();
		properties.stringPropertyNames().forEach(key -> map.put(key, properties.getProperty(key)));

		return fromMap(map, resolver);
	}

	/**
	 * Build a configuration from a dictionary, as given by OSGi Config Admin.
	 *
	 * @param dictionary configuration dictionary
	 * @param resolver   secret resolver
	 * @return connector configuration
	 * @throws ConnectorConfigException if the configuration is invalid
	 */
	public static ConnectorConfig fromDictionary(Dictionary<String, ?> dictionary, SecretResolver resolver)
	{
		Map<String, Object> map = new LinkedHashMap<>();
		Collections.list(dictionary.keys()).forEach(key -> map.put(key, dictionary.get(key)));

		return fromMap(map, resolver);
	}

	/**
	 * Build a configuration from a map.
	 *
	 * @param values   configuration values
	 * @param resolver secret resolver
	 * @return connector configuration
	 * @throws ConnectorConfigException if the configuration is invalid
	 */
	public static ConnectorConfig fromMap(Map<String, ?> values, SecretResolver resolver)
	{
		Map<String, String> settings = new LinkedHashMap<>();
		values.forEach((key, value) -> {
			if (value != null && !IGNORED_KEYS.contains(key)) settings.put(key, resolver.resolve(String.valueOf(value).trim()));
		});

		try
		{
			ConnectorConfig.Builder builder = ConnectorConfig.builder()
					.name(required(settings, "name"))
					.type(required(settings, "type"))
					.url(URI.create(required(settings, "url")))
					.auth(auth(settings));

			if (settings.containsKey("timeout.seconds")) builder.timeout(Duration.ofSeconds(Long.parseLong(settings.get("timeout.seconds"))));
			if (settings.containsKey("page.size")) builder.pageSize(Integer.parseInt(settings.get("page.size")));
			if (settings.containsKey("page.max")) builder.maxPageSize(Integer.parseInt(settings.get("page.max")));

			RetryPolicy defaults = RetryPolicy.defaults();
			if (settings.keySet().stream().anyMatch(key -> key.startsWith("retry.")))
			{
				builder.retry(new RetryPolicy(
						Integer.parseInt(settings.getOrDefault("retry.max.attempts", String.valueOf(defaults.maxAttempts()))),
						settings.containsKey("retry.initial.backoff.ms") ? Duration.ofMillis(Long.parseLong(settings.get("retry.initial.backoff.ms"))) : defaults.initialBackoff(),
						Double.parseDouble(settings.getOrDefault("retry.multiplier", String.valueOf(defaults.multiplier())))));
			}

			if (settings.containsKey("tls.truststore") || settings.containsKey("tls.protocols") || settings.containsKey("tls.certificates"))
			{
				builder.tls(new TlsConfig(
						settings.containsKey("tls.truststore") ? Path.of(settings.get("tls.truststore")) : null,
						settings.get("tls.truststore.password"),
						settings.containsKey("tls.protocols") ? split(settings.get("tls.protocols")) : null,
						settings.get("tls.certificates")));
			}

			if (settings.containsKey("proxy.host"))
			{
				builder.proxy(new ProxyConfig(settings.get("proxy.type"), settings.get("proxy.host"),
						Integer.parseInt(required(settings, "proxy.port")), settings.get("proxy.username"), settings.get("proxy.password")));
			}

			settings.forEach((key, value) -> {
				if (!KNOWN_KEYS.contains(key)) builder.extra(key, value);
			});

			return builder.build();
		}
		catch (ConnectorConfigException e)
		{
			throw e;
		}
		catch (RuntimeException e)
		{
			throw new ConnectorConfigException("Invalid connector configuration: " + e.getMessage(), null, e);
		}
	}

	private static AuthConfig auth(Map<String, String> settings)
	{
		String type = settings.get("auth.type");
		if (type == null) return null;

		switch (type.toLowerCase())
		{
			case "none":
				return AuthConfig.none();
			case "basic":
				return AuthConfig.basic(required(settings, "username"), settings.get("password"));
			case "oauth_client_credentials":
				return AuthConfig.oauthClientCredentials(settings.get("token.url"), required(settings, "client.id"),
						settings.get("client.secret"), settings.get("scope"));
			case "oauth_password":
				return AuthConfig.oauthPassword(settings.get("token.url"), required(settings, "client.id"),
						settings.get("client.secret"), required(settings, "username"), settings.get("password"), settings.get("scope"));
			default:
				throw new ConnectorConfigException("Unknown auth.type '" + type + "' (expected none, basic, oauth_client_credentials or oauth_password)");
		}
	}

	private static List<String> split(String text)
	{
		List<String> parts = new ArrayList<>();
		for (String part : text.split(","))
		{
			if (!part.trim().isEmpty()) parts.add(part.trim());
		}

		return parts;
	}

	private static String required(Map<String, String> settings, String key)
	{
		String value = settings.get(key);
		if (value == null || value.isEmpty()) throw new ConnectorConfigException("Missing connector configuration key '" + key + "'");

		return value;
	}
}
