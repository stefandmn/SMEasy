package org.smeasy.snow.impl;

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

import com.fasterxml.jackson.databind.JsonNode;
import org.smeasy.core.api.SMEasy;
import org.smeasy.core.api.config.AuthConfig;
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.exception.SMEasyException;
import org.smeasy.core.http.HttpBody;
import org.smeasy.core.http.HttpResult;
import org.smeasy.core.http.HttpStreamResult;
import org.smeasy.core.http.HttpTransport;
import org.smeasy.core.http.Json;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Server information of a ServiceNow instance:
 * <ol>
 * 	<li>system properties through the Table API (<code>glide.war</code>, <code>glide.installation.*</code>,
 * 	<code>glide.product.*</code>), readable with any authentication;</li>
 * 	<li>with basic authentication (and unless <code>info.xmlstats = false</code>), selected values of
 * 	<code>/xmlstats.do</code> (instance, build, node, JVM, operating system, database). <code>xmlstats.do</code> is a UI
 * 	page that ignores basic authentication: a UI session is opened (<code>POST /login.do</code>), used and closed
 * 	(<code>/logout.do</code>); the user needs the admin role. A failure only leaves these values out
 * 	(<code>xmlstats</code> in the details tells why).</li>
 * </ol>
 * Verified on a PDI (Brazil, 2026-12-01): basic authentication on <code>xmlstats.do</code> redirects to
 * <code>logout_redirect.do</code>; with a UI session the page returns about 2.4 MB of XML.
 */
public final class ServiceNowServerInfo
{
	private static final Logger LOG = LoggerFactory.getLogger(ServiceNowServerInfo.class);

	private static final List<String> PROPERTIES = Arrays.asList("glide.war", "glide.installation.name", "glide.installation.production",
			"glide.product.name", "glide.product.description");

	/**
	 * Values taken from <code>xmlstats.do</code> (first occurrence of each element), in this order. The instance writes
	 * the page slowly (PDI, 2026-12-01: build and database values after ~16 s, the JVM section after ~60 s), so the
	 * reading stops once these are found: no value of the JVM section.
	 */
	static final List<String> XMLSTATS = Arrays.asList("instance_name", "instance_type", "instance_current_version", "glide.build.name",
			"glide.build.tag", "glide.build.date", "build", "servlet.info", "servlet.started", "system.hostname",
			"system.os.name", "system.os.version", "system.java.version", "system.memory.max", "db.rdbms",
			"db.product_name", "db.product_version", "engine_version", "db.name", "db.url", "db.driver_name", "db.driver_version");

	private ServiceNowServerInfo()
	{
        //nothing hto be done here
	}

	/**
	 * Read the server information.
	 *
	 * @param transport authenticated transport
	 * @param config    connector configuration
	 * @return server information
	 */
	public static SMEasy.ServerInfo read(HttpTransport transport, ConnectorConfig config)
	{
		Map<String, String> details = new LinkedHashMap<>();

		JsonNode result = transport.execute(transport.call("GET", "/api/now/table/sys_properties")
				.query("sysparm_query", "nameIN" + String.join(",", PROPERTIES))
				.query("sysparm_fields", "name,value")
				.context("info", "sys_properties")
				.build()).json().path("result");
		Map<String, String> properties = new HashMap<>();
		for (JsonNode property : result) properties.put(Json.text(property, "name"), Json.text(property, "value"));
		for (String name : PROPERTIES)
		{
			if (properties.get(name) != null) details.put(name, properties.get(name));
		}

		AuthConfig auth = config.auth();
		boolean stats = !"false".equalsIgnoreCase(config.extra().get("info.xmlstats"));
		if (stats && auth != null && auth.type() == AuthConfig.Type.BASIC) xmlstats(transport, auth, details);
		else details.put("xmlstats", stats ? "not read (needs basic authentication)" : "not read (info.xmlstats = false)");

		return info(details);
	}

	/**
	 * Build the information from the details.
	 *
	 * @param details values read
	 * @return server information
	 */
	static SMEasy.ServerInfo info(Map<String, String> details)
	{
		String war = details.get("glide.war");
		String version = details.get("glide.build.name");
		if (version == null && war != null && war.startsWith("glide-") && war.indexOf('-', 6) > 6)
		{
			String release = war.substring(6, war.indexOf('-', 6));
			version = release.substring(0, 1).toUpperCase(Locale.ROOT) + release.substring(1);
		}

		String build = details.get("glide.build.tag");
		if (build == null && war != null) build = war.endsWith(".zip") ? war.substring(0, war.length() - 4) : war;

		String databaseVersion = details.get("engine_version");
		if (databaseVersion == null) databaseVersion = details.get("db.product_version");

		// the JDBC product name says MySQL for the MariaDB engine of the instances
		String database = details.get("db.product_name");
		if (databaseVersion != null && databaseVersion.contains("MariaDB")) database = "MariaDB";

		return new SMEasy.ServerInfo("ServiceNow", version, build, database, databaseVersion, details);
	}

	private static void xmlstats(HttpTransport transport, AuthConfig auth, Map<String, String> details)
	{
		Map<String, String> form = new LinkedHashMap<>();
		form.put("user_name", auth.username());
		form.put("user_password", auth.password());
		form.put("sys_action", "sysverb_login");

		try
		{
			HttpResult login = transport.execute(transport.call("POST", "/login.do").body(HttpBody.ofForm(form)).throwOnError(false)
					.retryEnabled(false).context("info", "login").build());
			String cookies = cookies(login.headers());
			if (cookies.isEmpty())
			{
				details.put("xmlstats", "not read (no UI session, HTTP " + login.status() + ")");
				return;
			}

			try (HttpStreamResult stats = transport.executeStream(transport.call("GET", "/xmlstats.do").header("Cookie", cookies)
					.throwOnError(false).context("info", "xmlstats").build()))
			{
				if (stats.status() != 200 || !stats.header("Content-Type").orElse("").contains("xml"))
				{
					details.put("xmlstats", "not read (HTTP " + stats.status() + ", the user needs the admin role)");
				}
				else details.putAll(parse(stats.body()));
			}
			catch (SMEasyException e)
			{
				details.put("xmlstats", "not read (HTTP " + e.getHttpStatus() + ", the user needs the admin role)");
			}
			finally
			{
				transport.execute(transport.call("GET", "/logout.do").header("Cookie", cookies).throwOnError(false).context("info", "logout").build());
			}
		}
		catch (IOException | RuntimeException e)
		{
			details.put("xmlstats", "not read (" + e.getMessage() + ")");
			LOG.debug("xmlstats.do not read", e);
		}
	}

	private static String cookies(Map<String, List<String>> headers)
	{
		List<String> pairs = new ArrayList<>();
		for (Map.Entry<String, List<String>> header : headers.entrySet())
		{
			if (header.getKey() == null || !header.getKey().equalsIgnoreCase("Set-Cookie")) continue;
			for (String cookie : header.getValue())
			{
				String pair = cookie.contains(";") ? cookie.substring(0, cookie.indexOf(';')) : cookie;
				if (pair.contains("=") && !pair.endsWith("=")) pairs.add(pair.trim());
			}
		}
		return String.join("; ", pairs);
	}

	/**
	 * Take the {@link #XMLSTATS} values (first occurrence of each element) from an <code>xmlstats.do</code> document.
	 *
	 * @param in XML document
	 * @return values in the {@link #XMLSTATS} order
	 * @throws IOException if the document cannot be read
	 */
	static Map<String, String> parse(InputStream in) throws IOException
	{
		Map<String, String> found = new HashMap<>();
		long start = System.nanoTime();
		try
		{
			XMLInputFactory factory = XMLInputFactory.newFactory();
			factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
			factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
			XMLStreamReader xml = factory.createXMLStreamReader(in);

			String element = null;
			StringBuilder text = new StringBuilder();
			while (xml.hasNext() && found.size() < XMLSTATS.size())
			{
				int event = xml.next();
				if (event == XMLStreamConstants.START_ELEMENT)
				{
					element = XMLSTATS.contains(xml.getLocalName()) && !found.containsKey(xml.getLocalName()) ? xml.getLocalName() : null;
					text.setLength(0);
				}
				else if ((event == XMLStreamConstants.CHARACTERS || event == XMLStreamConstants.CDATA) && element != null) text.append(xml.getText());
				else if (event == XMLStreamConstants.END_ELEMENT && element != null)
				{
					if (text.toString().trim().length() > 0) found.put(element, text.toString().trim());
					element = null;
				}
			}
			xml.close();
			LOG.debug("xmlstats.do: {} of {} values, read in {} ms", found.size(), XMLSTATS.size(), (System.nanoTime() - start) / 1000000);
		}
		catch (XMLStreamException e)
		{
			throw new IOException("xmlstats.do is not valid XML: " + e.getMessage(), e);
		}

		Map<String, String> ordered = new LinkedHashMap<>();
		for (String name : XMLSTATS)
		{
			if (found.containsKey(name)) ordered.put(name, found.get(name));
		}
		return ordered;
	}
}
