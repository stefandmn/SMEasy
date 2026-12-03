package org.smeasy.shell.sources;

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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smeasy.core.api.Connector;
import org.smeasy.core.http.HttpConnector;
import org.smeasy.core.http.InvokeRequest;
import org.smeasy.core.http.InvokeResponse;
import org.smeasy.shell.ShellContext;
import org.smeasy.shell.ShellException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;

/**
 * Sources and formats of the <code>import</code> and <code>export</code> actions.
 * <ul>
 * 	<li>sources ({@link #resolve(String, ShellContext)}): a local file, a URL <code>http(s)://...</code> (anonymous
 * 	GET), or an API of a connector <code>&lt;connector&gt;:/path?query</code> (GET through
 * 	{@link HttpConnector#invoke}, with the authentication, TLS and retry of the connector);</li>
 * 	<li>formats by type: the built-in formats (csv / txt / tsv, xml, json, xlsx / xls), the {@link SourceFormat}
 * 	providers of the class path ({@link ServiceLoader}) and the formats registered with {@link #register}; a format
 * 	registered later replaces the earlier one for its types;</li>
 * 	<li>the type of a source: the given type, else the extension of its name, else its content type, else
 * 	<code>csv</code>.</li>
 * </ul>
 */
public final class Sources
{
	private static final Logger log = LoggerFactory.getLogger(Sources.class);

	private static final Map<String, SourceFormat> FORMATS = new LinkedHashMap<>();
	private static final Duration URL_TIMEOUT = Duration.ofSeconds(60);

	static
	{
		register(new CsvFormat());
		register(new XmlFormat());
		register(new JsonFormat());
		register(new ExcelFormat());

		try
		{
			for (SourceFormat format : ServiceLoader.load(SourceFormat.class, Sources.class.getClassLoader())) register(format);
		}
		catch (ServiceConfigurationError e)
		{
			log.warn("Source format provider ignored: {}", e.getMessage());
		}
	}

	private Sources()
	{
	}

	/**
	 * Register a format for its types.
	 *
	 * @param format format
	 */
	public static synchronized void register(SourceFormat format)
	{
		for (String type : format.types()) FORMATS.put(type.toLowerCase(Locale.ROOT), format);
	}

	/**
	 * Get the registered formats.
	 *
	 * @return formats
	 */
	public static synchronized Collection<SourceFormat> formats()
	{
		return Collections.unmodifiableCollection(new LinkedHashSet<>(FORMATS.values()));
	}

	/**
	 * Get the format of a type.
	 *
	 * @param type type
	 * @return format
	 * @throws ShellException if no format handles the type
	 */
	public static synchronized SourceFormat format(String type)
	{
		SourceFormat format = FORMATS.get(type);
		if (format == null) throw new ShellException("Unsupported type '" + type + "' (known: " + FORMATS.keySet() + ")");
		return format;
	}

	/**
	 * Resolve a location: <code>http(s)://...</code>, <code>&lt;connector&gt;:/path?query</code> (a known connector
	 * name), or a file relative to the working directory.
	 *
	 * @param location location
	 * @param context  context giving the connectors and the working directory
	 * @return source
	 */
	public static Source resolve(String location, ShellContext context)
	{
		String lower = location.toLowerCase(Locale.ROOT);
		if (lower.startsWith("http://") || lower.startsWith("https://")) return url(URI.create(location));

		int colon = location.indexOf(":/");
		if (colon > 0 && context.connectorNames().contains(location.substring(0, colon)))
		{
			return api(context.connector(location.substring(0, colon)), location.substring(colon + 1));
		}

		return Source.file(context.file(location));
	}

	/**
	 * Get the source of a URL: an anonymous GET, following redirects, made when the source is first used.
	 *
	 * @param url URL
	 * @return source
	 */
	public static Source url(URI url)
	{
		return new Source()
		{
			private HttpResponse<InputStream> response;

			private HttpResponse<InputStream> fetch() throws IOException
			{
				if (response != null) return response;
				try
				{
					HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(URL_TIMEOUT).build();
					response = client.send(HttpRequest.newBuilder(url).timeout(URL_TIMEOUT).GET().build(), HttpResponse.BodyHandlers.ofInputStream());
				}
				catch (InterruptedException e)
				{
					Thread.currentThread().interrupt();
					throw new IOException("Interrupted while reading " + url, e);
				}
				if (response.statusCode() / 100 != 2)
				{
					response.body().close();
					throw new IOException("HTTP " + response.statusCode() + " for " + url);
				}
				return response;
			}

			@Override
			public String name()
			{
				return url.getPath() != null ? url.getPath() : url.toString();
			}

			@Override
			public String contentType()
			{
				try
				{
					return fetch().headers().firstValue("Content-Type").orElse(null);
				}
				catch (IOException e)
				{
					return null;
				}
			}

			@Override
			public InputStream open() throws IOException
			{
				return fetch().body();
			}
		};
	}

	/**
	 * Get the source of an API of a connector: a GET of a path relative to its base URL.
	 *
	 * @param connector connector (an HTTP connector)
	 * @param path      path with an optional query, e.g. <code>/api/now/table/incident?sysparm_limit=10</code>
	 * @return source
	 * @throws ShellException if the connector has no HTTP API
	 */
	public static Source api(Connector connector, String path)
	{
		if (!(connector instanceof HttpConnector))
		{
			throw new ShellException("Connector '" + connector.name() + "' (" + connector.type() + ") has no HTTP API to read from");
		}

		int question = path.indexOf('?');
		InvokeRequest request = InvokeRequest.get(question >= 0 ? path.substring(0, question) : path);
		if (question >= 0)
		{
			for (String pair : path.substring(question + 1).split("&"))
			{
				if (pair.isEmpty()) continue;
				int equals = pair.indexOf('=');
				String name = URLDecoder.decode(equals >= 0 ? pair.substring(0, equals) : pair, StandardCharsets.UTF_8);
				String value = equals >= 0 ? URLDecoder.decode(pair.substring(equals + 1), StandardCharsets.UTF_8) : "";
				request = request.withQuery(name, value);
			}
		}

		InvokeRequest call = request;
		return new Source()
		{
			private InvokeResponse response;

			private InvokeResponse fetch() throws IOException
			{
				if (response != null) return response;
				response = ((HttpConnector) connector).invoke(call);
				if (!response.isSuccess()) throw new IOException("HTTP " + response.status() + " for " + connector.name() + ":" + path);
				return response;
			}

			@Override
			public String name()
			{
				return call.path();
			}

			@Override
			public String contentType()
			{
				try
				{
					return fetch().contentType();
				}
				catch (IOException e)
				{
					return null;
				}
			}

			@Override
			public InputStream open() throws IOException
			{
				return new ByteArrayInputStream(fetch().body());
			}
		};
	}

	/**
	 * Get the type of a source: the given type, else the extension of its name, else its content type, else
	 * <code>csv</code>.
	 *
	 * @param source source
	 * @param type   type, <code>null</code> to find it
	 * @return type in lower case
	 */
	public static String type(Source source, String type)
	{
		if (type != null) return type.toLowerCase(Locale.ROOT);

		String extension = extension(source.name());
		if (extension != null) return extension;

		String contentType = source.contentType();
		if (contentType != null)
		{
			String content = contentType.toLowerCase(Locale.ROOT);
			if (content.contains("json")) return "json";
			if (content.contains("xml") && !content.contains("spreadsheetml")) return "xml";
			if (content.contains("spreadsheetml")) return "xlsx";
			if (content.contains("ms-excel")) return "xls";
			if (content.contains("tab-separated")) return "tsv";
		}
		return "csv";
	}

	/**
	 * Get the type of a file: the given type, else its extension, else <code>csv</code>.
	 *
	 * @param file file
	 * @param type type, <code>null</code> to use the extension
	 * @return type in lower case
	 */
	public static String type(Path file, String type)
	{
		if (type != null) return type.toLowerCase(Locale.ROOT);
		String extension = extension(file.getFileName().toString());
		return extension != null ? extension : "csv";
	}

	private static String extension(String name)
	{
		if (name == null) return null;
		String last = name.substring(name.lastIndexOf('/') + 1);
		int dot = last.lastIndexOf('.');
		if (dot < 0 || dot == last.length() - 1) return null;

		String extension = last.substring(dot + 1).toLowerCase(Locale.ROOT);
		return FORMATS.containsKey(extension) ? extension : null;
	}

	/**
	 * Open a source for reading.
	 *
	 * @param source  source
	 * @param options source options (type, header, separator, ...)
	 * @return reader
	 * @throws IOException     if the source cannot be read
	 * @throws ShellException if the type is not supported
	 */
	public static SourceReader reader(Source source, SourceOptions options) throws IOException
	{
		String type = type(source, options.type());
		log.debug("Source {}: read as {}", source.name(), type);
		return format(type).reader(source, type, options);
	}

	/**
	 * Create a file.
	 *
	 * @param file    file
	 * @param header  column names
	 * @param options options (type, separator)
	 * @return writer
	 * @throws IOException     if the file cannot be created
	 * @throws ShellException if the type cannot be written
	 */
	public static SourceWriter writer(Path file, List<String> header, SourceOptions options) throws IOException
	{
		String type = type(file, options.type());
		log.debug("File {}: written as {}", file, type);
		return format(type).writer(file, type, header, options);
	}
}
