package org.smeasy.helix.impl;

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
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.smeasy.core.api.exception.ConversionException;
import org.smeasy.core.api.model.AttachmentAttribute;
import org.smeasy.core.api.model.AttachmentContent;
import org.smeasy.core.api.model.Attribute;
import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.model.Currency;
import org.smeasy.core.api.schema.AttributeDefinition;
import org.smeasy.core.api.schema.AttributeType;
import org.smeasy.core.http.HttpBody;
import org.smeasy.core.http.HttpStreamResult;
import org.smeasy.core.http.HttpTransport;
import org.smeasy.core.http.Json;

import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Entries of the AR REST API (<code>{"values":{...},"_links":{"self":[{"href":"..."}]}}</code>), read into and
 * written from items. Values are keyed by field name; the raw value is the JSON text (selection fields carry the
 * selection name, date/time fields ISO 8601 text such as <code>2026-11-30T10:15:00.000+0000</code>).
 * <p>
 * Attachment fields (<code>{"name":"file.txt","sizeBytes":5}</code>) become {@link AttachmentAttribute}s named by
 * the field, loaded only when attachments are asked for; their content is downloaded lazily from
 * <code>/api/arsys/v1/entry/{form}/{id}/attach/{field}</code>. They are written in the same request as the
 * entry, as a <code>multipart/form-data</code> body (<code>entry</code> part plus one
 * <code>attach-&lt;field&gt;</code> part per file); a removed attachment is written as a <code>null</code> value.
 * <p>
 * To verify on a server: the JSON shapes of diary, currency and attachment values, the date format accepted on
 * writes, and the multipart part names.
 */
public final class HelixEntries
{
	/** Date/time format written to the server. */
	public static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSZ").withZone(ZoneOffset.UTC);

	private HelixEntries()
	{
        //nothing hto be done here
	}

	/**
	 * Encode a form name or field name as a path segment.
	 *
	 * @param name name
	 * @return encoded segment
	 */
	public static String segment(String name)
	{
		return URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20");
	}

	/**
	 * Get the entry id of an entry, from its <code>self</code> link or its Request ID field.
	 *
	 * @param entry entry
	 * @param form  form description
	 * @return entry id, <code>null</code> if unknown
	 */
	public static String id(JsonNode entry, HelixFormLoader.FormInfo form)
	{
		String id = Json.text(entry.path("values"), form.field(HelixFormLoader.REQUEST_ID));
		if (id != null) return id;

		return lastSegment(Json.text(entry.path("_links").path("self").path(0), "href"));
	}

	/**
	 * Get the last segment of a URL (e.g. the entry id of a <code>Location</code> header).
	 *
	 * @param url URL
	 * @return decoded last segment, <code>null</code> if none
	 */
	public static String lastSegment(String url)
	{
		if (url == null) return null;

		String path = url.contains("?") ? url.substring(0, url.indexOf('?')) : url;
		if (path.endsWith("/")) path = path.substring(0, path.length() - 1);

		String segment = path.substring(path.lastIndexOf('/') + 1);
		return segment.isEmpty() ? null : java.net.URLDecoder.decode(segment, StandardCharsets.UTF_8);
	}

	/**
	 * Load an entry into an item: system fields, attributes and, when asked, attachments.
	 *
	 * @param item        item
	 * @param entry       entry
	 * @param form        form description
	 * @param attachments loader of attachment content, <code>null</code> to skip attachments
	 */
	public static void load(CoreItem item, JsonNode entry, HelixFormLoader.FormInfo form, Downloads attachments)
	{
		JsonNode values = entry.path("values");
		String id = id(entry, form);

		item.setSystemFields(id,
				instant(Json.text(values, form.field(HelixFormLoader.CREATE_DATE))),
				Json.text(values, form.field(HelixFormLoader.SUBMITTER)),
				instant(Json.text(values, form.field(HelixFormLoader.MODIFIED_DATE))),
				Json.text(values, form.field(HelixFormLoader.LAST_MODIFIED_BY)),
				null, null);

		Iterator<Map.Entry<String, JsonNode>> fields = values.fields();
		while (fields.hasNext())
		{
			Map.Entry<String, JsonNode> field = fields.next();
			String name = field.getKey();
			if (form.isSystem(name)) continue;

			AttributeDefinition definition = form.type().attribute(name);
			if (form.attachmentFields().contains(name))
			{
				item.dropAttachment(name);
				if (attachments != null && field.getValue().isObject())
				{
					item.setAttachment(attachment(name, definition, field.getValue(), attachments.content(item.getName(), id, name, field.getValue())));
				}
				continue;
			}

			Attribute attribute = item.getAttribute(name);
			if (attribute == null)
			{
				attribute = new Attribute(name, definition);
				item.setAttribute(attribute);
			}

			Currency currency = currency(field.getValue());
			attribute.load(currency != null ? currency : raw(field.getValue()), null);
		}

		item.markClean();
	}

	/**
	 * Get the raw text of a value.
	 *
	 * @param value JSON value
	 * @return raw text (JSON text for objects and arrays), <code>null</code> for JSON null
	 */
	public static String raw(JsonNode value)
	{
		if (value == null || value.isNull() || value.isMissingNode()) return null;
		if (value.isContainerNode()) return new String(Json.write(value), StandardCharsets.UTF_8);
		return value.asText();
	}

	/**
	 * Build the <code>values</code> object of a write.
	 *
	 * @param attributes attributes to write
	 * @return values object
	 */
	public static ObjectNode values(Collection<Attribute> attributes)
	{
		ObjectNode values = JsonNodeFactory.instance.objectNode();
		for (Attribute attribute : attributes)
		{
			values.set(attribute.getName(), encode(attribute.getName(), attribute.getValue()));
		}

		return values;
	}

	/**
	 * Encode a value for a write.
	 *
	 * @param name  attribute name, for error messages
	 * @param value value
	 * @return JSON value
	 */
	public static JsonNode encode(String name, Object value)
	{
		JsonNodeFactory json = JsonNodeFactory.instance;

		if (value == null) return json.nullNode();
		if (value instanceof String) return json.textNode((String) value);
		if (value instanceof Integer || value instanceof Long) return json.numberNode(((Number) value).longValue());
		if (value instanceof BigDecimal) return json.numberNode((BigDecimal) value);
		if (value instanceof Number) return json.numberNode(new BigDecimal(value.toString()));
		if (value instanceof Boolean) return json.numberNode(((Boolean) value) ? 1 : 0);
		if (value instanceof Instant) return json.textNode(DATE_TIME.format((Instant) value));
		if (value instanceof LocalDate || value instanceof LocalTime) return json.textNode(value.toString());
		if (value instanceof Duration) return json.numberNode(((Duration) value).getSeconds());
		if (value instanceof Currency)
		{
			Currency currency = (Currency) value;
			ObjectNode node = json.objectNode();
			node.put("decimal", currency.amount());
			node.put("currencyCode", currency.code());
			return node;
		}
		if (value instanceof List) return json.textNode(String.join(";", ((List<?>) value).stream().map(String::valueOf).toArray(String[]::new)));

		throw new ConversionException("Value of type " + value.getClass().getName() + " cannot be written to field '" + name + "'",
				name, value.getClass(), String.valueOf(value), null);
	}

	/**
	 * Build a write body: JSON, or multipart when attachments are written.
	 *
	 * @param values      values object (attachment fields included)
	 * @param attachments new attachments, keyed by target field
	 * @return request body
	 */
	public static HttpBody body(ObjectNode values, Map<String, AttachmentAttribute> attachments)
	{
		ObjectNode entry = JsonNodeFactory.instance.objectNode();
		entry.set("values", values);
		if (attachments.isEmpty()) return HttpBody.ofJsonValue(entry);

		String boundary = "smeasy-" + UUID.randomUUID();
		ByteArrayOutputStream out = new ByteArrayOutputStream();

		part(out, boundary, "entry", null, HttpBody.JSON);
		out.writeBytes(Json.write(entry));

		for (Map.Entry<String, AttachmentAttribute> attachment : attachments.entrySet())
		{
			AttachmentAttribute file = attachment.getValue();
			part(out, boundary, "attach-" + attachment.getKey(), file.getFileName(),
					file.getContentType() != null ? file.getContentType() : "application/octet-stream");

			try (InputStream in = file.getContent().openStream())
			{
				in.transferTo(out);
			}
			catch (IOException e)
			{
				throw new UncheckedIOException("Cannot read attachment '" + file.getFileName() + "'", e);
			}
		}

		out.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
		return HttpBody.ofBytes(out.toByteArray(), "multipart/form-data; boundary=" + boundary);
	}

	private static void part(ByteArrayOutputStream out, String boundary, String name, String fileName, String contentType)
	{
		StringBuilder head = new StringBuilder();
		if (out.size() > 0) head.append("\r\n");
		head.append("--").append(boundary).append("\r\n")
				.append("Content-Disposition: form-data; name=\"").append(name.replace("\"", "%22")).append('"');
		if (fileName != null) head.append("; filename=\"").append(fileName.replace("\"", "%22")).append('"');
		head.append("\r\nContent-Type: ").append(contentType).append("\r\n\r\n");

		out.writeBytes(head.toString().getBytes(StandardCharsets.UTF_8));
	}

	private static AttachmentAttribute attachment(String field, AttributeDefinition definition, JsonNode value, AttachmentContent content)
	{
		String size = Json.text(value, "sizeBytes");
		return new AttachmentAttribute(field, definition != null ? definition : AttributeDefinition.of(field, AttributeType.ATTACHMENT),
				field, Json.text(value, "name"), AttachmentContent.guessContentType(String.valueOf(Json.text(value, "name"))),
				size != null ? Long.parseLong(size.trim()) : -1, null, null, content);
	}

	private static Currency currency(JsonNode value)
	{
		if (value == null || !value.isObject() || !value.has("decimal")) return null;

		String code = Json.text(value, "currencyCode");
		if (code == null) code = Json.text(value, "currency");
		return code != null ? new Currency(new BigDecimal(value.get("decimal").asText()), code) : null;
	}

	private static Instant instant(String text)
	{
		if (text == null || text.isEmpty()) return null;

		try
		{
			return DATE_TIME.parse(text, Instant::from);
		}
		catch (RuntimeException e)
		{
			return Instant.parse(text);
		}
	}

	/**
	 * Source of the content of stored attachments.
	 */
	@FunctionalInterface
	public interface Downloads
	{
		/**
		 * Get the (lazy) content of an attachment field.
		 *
		 * @param form  form name
		 * @param id    entry id
		 * @param field attachment field
		 * @param value value of the field
		 * @return content
		 */
		AttachmentContent content(String form, String id, String field, JsonNode value);
	}

	/**
	 * Create the source of attachment content of a transport.
	 *
	 * @param transport authenticated transport
	 * @return downloads
	 */
	public static Downloads downloads(HttpTransport transport)
	{
		return (form, id, field, value) -> {
			String size = Json.text(value, "sizeBytes");
			long length = size != null ? Long.parseLong(size.trim()) : -1;
			String type = AttachmentContent.guessContentType(String.valueOf(Json.text(value, "name")));

			return new AttachmentContent()
			{
				@Override
				public InputStream openStream()
				{
					HttpStreamResult result = transport.executeStream(transport.call("GET",
							"/api/arsys/v1/entry/" + segment(form) + "/" + segment(id) + "/attach/" + segment(field))
							.header("Accept", "*/*")
							.context("download", form)
							.build());

					return new FilterInputStream(result.body())
					{
						@Override
						public void close() throws IOException
						{
							result.close();
						}
					};
				}

				@Override
				public long length()
				{
					return length;
				}

				@Override
				public String contentType()
				{
					return type;
				}

				@Override
				public boolean isRepeatable()
				{
					return true;
				}
			};
		};
	}
}
