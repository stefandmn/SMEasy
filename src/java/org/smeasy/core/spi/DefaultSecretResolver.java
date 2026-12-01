package org.smeasy.core.spi;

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

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Default {@link SecretResolver}: environment variables and system properties.
 */
final class DefaultSecretResolver implements SecretResolver
{
	/** Shared instance. */
	static final DefaultSecretResolver INSTANCE = new DefaultSecretResolver();

	private static final Pattern REFERENCE = Pattern.compile("\\$\\{(env|sys):([^}]+)}");

	private DefaultSecretResolver()
	{
	}

	@Override
	public String resolve(String value)
	{
		if (value == null || !value.contains("${")) return value;

		Matcher matcher = REFERENCE.matcher(value);
		StringBuilder result = new StringBuilder();

		while (matcher.find())
		{
			String source = matcher.group(1);
			String name = matcher.group(2);
			String resolved = source.equals("env") ? System.getenv(name) : System.getProperty(name);

			if (resolved == null) throw new ConnectorConfigException("Secret reference ${" + source + ":" + name + "} cannot be resolved");
			matcher.appendReplacement(result, Matcher.quoteReplacement(resolved));
		}

		matcher.appendTail(result);

		return result.toString();
	}
}
