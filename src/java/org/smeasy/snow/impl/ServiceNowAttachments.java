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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.fasterxml.jackson.databind.JsonNode;
import org.smeasy.core.api.exception.NotFoundException;
import org.smeasy.core.api.model.AttachmentAttribute;
import org.smeasy.core.api.model.AttachmentContent;
import org.smeasy.core.api.schema.AttributeDefinition;
import org.smeasy.core.api.schema.AttributeType;
import org.smeasy.core.http.HttpBody;
import org.smeasy.core.http.HttpResult;
import org.smeasy.core.http.HttpStreamResult;
import org.smeasy.core.http.HttpTransport;
import org.smeasy.core.http.Json;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Client of the ServiceNow Attachment API (<code>/api/now/attachment</code>). Attachments are exposed as
 * attributes named <code>attachment:&lt;sys_id&gt;</code>; their content is downloaded only when opened.
 */
public final class ServiceNowAttachments
{
	private static final Logger log = LoggerFactory.getLogger(ServiceNowAttachments.class);

	/** Name prefix of attachment attributes. */
	public static final String PREFIX = "attachment:";

	private static final int PAGE = 1000;
	private static final String FIELDS = "sys_id,file_name,content_type,size_bytes,sys_created_on,sys_created_by,table_sys_id";

	private final HttpTransport transport;

	/**
	 * Create a client.
	 *
	 * @param transport authenticated transport
	 */
	public ServiceNowAttachments(HttpTransport transport)
	{
		this.transport = transport;
	}

	/**
	 * List the attachments of records, with one query for all of them.
	 *
	 * @param table table name
	 * @param ids   record identifiers
	 * @return attachment attributes by record identifier
	 */
	public Map<String, List<AttachmentAttribute>> list(String table, Collection<String> ids)
	{
		Map<String, List<AttachmentAttribute>> result = new LinkedHashMap<>();
		if (ids.isEmpty()) return result;

		String query = "table_name=" + table + "^" + (ids.size() == 1 ? "table_sys_id=" + ids.iterator().next()
				: "table_sys_idIN" + String.join(",", ids)) + "^ORDERBYsys_created_on^ORDERBYsys_id";

		for (int offset = 0; ; offset += PAGE)
		{
			HttpResult page = transport.execute(transport.call("GET", "/api/now/attachment")
					.query("sysparm_query", query)
					.query("sysparm_fields", FIELDS)
					.query("sysparm_limit", PAGE)
					.query("sysparm_offset", offset)
					.context("attachments", table)
					.build());

			JsonNode rows = page.json().path("result");
			rows.forEach(row -> result.computeIfAbsent(Json.text(row, "table_sys_id"), key -> new ArrayList<>()).add(attribute(row)));
			if (rows.size() < PAGE)
			{
				log.debug("[{}] attachments of {} {} record(s): {} file(s)", transport.config().name(), table, ids.size(), offset + rows.size());
				return result;
			}
		}
	}

	/**
	 * Upload a new attachment to a record. Never retried automatically.
	 *
	 * @param table      table name
	 * @param id         record identifier
	 * @param attachment new attachment
	 * @return the stored attachment
	 */
	public AttachmentAttribute upload(String table, String id, AttachmentAttribute attachment)
	{
		HttpResult result = transport.execute(transport.call("POST", "/api/now/attachment/file")
				.query("table_name", table)
				.query("table_sys_id", id)
				.query("file_name", attachment.getFileName())
				.body(HttpBody.ofContent(attachment.getContent(), attachment.getContentType()))
				.context("upload", table)
				.build());

		AttachmentAttribute stored = attribute(result.json().path("result"));
		log.debug("[{}] attachment '{}' uploaded to {} {} ({} bytes)", transport.config().name(), attachment.getFileName(), table, id, stored.getContentSize());
		return stored;
	}

	/**
	 * Delete an attachment; an attachment that no longer exists is ignored.
	 *
	 * @param table      table name, for error reporting
	 * @param attachment stored attachment
	 */
	public void delete(String table, AttachmentAttribute attachment)
	{
		try
		{
			transport.execute(transport.call("DELETE", "/api/now/attachment/" + attachment.getAttachmentId())
					.context("delete", table).build());
			log.debug("[{}] attachment '{}' of {} deleted", transport.config().name(), attachment.getFileName(), table);
		}
		catch (NotFoundException e)
		{
			log.debug("[{}] attachment '{}' of {} already deleted", transport.config().name(), attachment.getFileName(), table);
		}
	}

	private AttachmentAttribute attribute(JsonNode row)
	{
		String sysId = Json.text(row, "sys_id");
		String name = PREFIX + sysId;
		String type = Json.text(row, "content_type");
		String size = Json.text(row, "size_bytes");
		long length = size != null && !size.isBlank() ? Long.parseLong(size.trim()) : -1;

		return new AttachmentAttribute(name, AttributeDefinition.of(name, AttributeType.ATTACHMENT), sysId,
				Json.text(row, "file_name"), type, length,
				ServiceNowValues.instant("sys_created_on", Json.text(row, "sys_created_on")),
				Json.text(row, "sys_created_by"), content(sysId, length, type));
	}

	private AttachmentContent content(String sysId, long length, String type)
	{
		return new AttachmentContent()
		{
			@Override
			public InputStream openStream()
			{
				HttpStreamResult result = transport.executeStream(transport.call("GET", "/api/now/attachment/" + sysId + "/file")
						.header("Accept", "*/*")
						.context("download", null)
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
	}
}
