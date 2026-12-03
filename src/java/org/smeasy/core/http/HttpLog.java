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

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Texts of the HTTP calls for the logs, with the secrets masked: the scheme of <code>Authorization</code> only
 * (<code>Basic ****</code>), cookies and the headers whose name speaks of a token, secret, password, session or key;
 * in the bodies the values of the fields <code>password</code>, <code>client_secret</code>, <code>access_token</code>,
 * <code>refresh_token</code>, <code>id_token</code>, ... (JSON, forms, XML) and every JWT. Bodies are cut at
 * {@link #MAX_BODY} characters; a binary body is shown by its size only.
 */
final class HttpLog
{
	/** Characters of a body written in the log */
	static final int MAX_BODY = 4000;

	private static final String MASK = "****";
	private static final String SECRET_NAMES = "password|passwd|pwd|client_secret|secret|access_token|refresh_token|id_token|token|api_key|apikey";

	/** JSON field: "password": "value" */
	private static final Pattern JSON_SECRET = Pattern.compile("(\"(?:" + SECRET_NAMES + ")\"\\s*:\\s*)\"(?:[^\"\\\\]|\\\\.)*\"", Pattern.CASE_INSENSITIVE);

	/** Form field: password=value */
	private static final Pattern FORM_SECRET = Pattern.compile("((?:^|[&?])(?:" + SECRET_NAMES + ")=)[^&\\s]*", Pattern.CASE_INSENSITIVE);

	/** XML element: &lt;password&gt;value&lt;/password&gt; */
	private static final Pattern XML_SECRET = Pattern.compile("(<(" + SECRET_NAMES + ")>)[^<]*(</\\2>)", Pattern.CASE_INSENSITIVE);

	/** A JWT, e.g. the AR-JWT token of Helix or an OAuth access token */
	private static final Pattern JWT = Pattern.compile("eyJ[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]*");

	private static final Pattern SECRET_HEADER = Pattern.compile(".*(token|secret|password|session|cookie|api-key|apikey).*", Pattern.CASE_INSENSITIVE);

	private HttpLog()
	{
        //protected constructor, thing to be done here
	}

	/**
	 * Get the URL of a call, the query decoded for reading and its secret parameters masked.
	 *
	 * @param uri URL
	 * @return text
	 */
	static String url(URI uri)
	{
		String base = uri.getScheme() + "://" + uri.getRawAuthority() + uri.getRawPath();
		String query = uri.getRawQuery();
		if (query == null || query.isEmpty()) return base;

		return base + "?" + mask(URLDecoder.decode(query.replace("+", "%2B"), StandardCharsets.UTF_8));
	}

	/**
	 * Get the headers, sorted by name, with the secret values masked.
	 *
	 * @param headers headers
	 * @return text
	 */
	static String headers(Map<String, List<String>> headers)
	{
		Map<String, String> sorted = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
		for (Map.Entry<String, List<String>> header : headers.entrySet())
		{
			if (header.getKey() == null) continue;
			sorted.put(header.getKey(), header(header.getKey(), String.join(", ", header.getValue())));
		}

		return sorted.toString();
	}

	/**
	 * Get the value of a header for the log.
	 *
	 * @param name  header name
	 * @param value header value
	 * @return value, masked when it is a secret
	 */
	static String header(String name, String value)
	{
		if (name.equalsIgnoreCase("Authorization") || name.equalsIgnoreCase("Proxy-Authorization"))
		{
			int space = value.indexOf(' ');
			return space > 0 ? value.substring(0, space) + " " + MASK : MASK;
		}

		if (SECRET_HEADER.matcher(name).matches()) return MASK;

		return mask(value);
	}

	/**
	 * Get a body for the log: text bodies (JSON, XML, forms, text) cut at {@link #MAX_BODY} characters and masked,
	 * other bodies by their size.
	 *
	 * @param body        content, <code>null</code> if not available
	 * @param length      full length, -1 if unknown
	 * @param contentType content type, <code>null</code> if unknown
	 * @return text
	 */
	static String body(byte[] body, long length, String contentType)
	{
		if (body == null) return length >= 0 ? "[" + length + " bytes, not shown]" : "[stream, not shown]";
		if (body.length == 0) return "[empty]";
		if (!isText(contentType)) return "[" + (length >= 0 ? length : body.length) + " bytes, " + contentType + "]";

		String text = new String(body, StandardCharsets.UTF_8);
		long size = length >= 0 ? length : body.length;
		String cut = text.length() > MAX_BODY ? text.substring(0, MAX_BODY) + "... [" + size + " bytes in all]" : text;

        return mask(cut);
	}

	/**
	 * Mask the secrets of a text: secret fields (JSON, form, XML) and JWTs.
	 *
	 * @param text text
	 * @return masked text
	 */
	static String mask(String text)
	{
		if (text == null) return null;

		String masked = JSON_SECRET.matcher(text).replaceAll("$1\"" + MASK + "\"");
		masked = FORM_SECRET.matcher(masked).replaceAll("$1" + MASK);
		masked = XML_SECRET.matcher(masked).replaceAll("$1" + MASK + "$3");

        return JWT.matcher(masked).replaceAll(MASK);
	}

	private static boolean isText(String contentType)
	{
		if (contentType == null) return true;

		String type = contentType.toLowerCase(Locale.ROOT);
		return type.startsWith("text/") || type.contains("json") || type.contains("xml") || type.contains("x-www-form-urlencoded")
				|| type.contains("javascript");
	}
}
