package org.smeasy.snow;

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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.smeasy.core.api.config.AuthConfig;
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.config.RetryPolicy;
import org.smeasy.core.api.exception.ConflictException;
import org.smeasy.core.api.exception.PartialFailureException;
import org.smeasy.core.api.model.AttachmentAttribute;
import org.smeasy.core.api.model.AttachmentContent;
import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.query.Criteria;
import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.core.http.TestServer.Reply;
import org.smeasy.core.http.TestServer;

import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Attachments and conditional update of the ServiceNow adapter.
 */
class ServiceNowWritesTest
{
	private static final String ATTACHMENT = "{\"sys_id\":\"f1\",\"file_name\":\"log.txt\",\"content_type\":\"text/plain\","
			+ "\"size_bytes\":\"5\",\"sys_created_on\":\"2026-11-29 18:40:00\",\"sys_created_by\":\"admin\",\"table_sys_id\":\"a1\"}";

	private TestServer server;
	private ServiceNowConnector connector;

	@BeforeEach
	void start() throws Exception
	{
		server = new TestServer();
		connector = ServiceNowConnector.create(ConnectorConfig.builder().name("pdi").type("snow").url(server.url())
				.auth(AuthConfig.basic("admin", "pw")).timeout(Duration.ofSeconds(5)).retry(RetryPolicy.disabled()).extra("check.attributes", "false").build());
	}

	@AfterEach
	void stop()
	{
		server.close();
	}

	private static String record(String id, long version, String state)
	{
		return "{\"sys_id\":\"" + id + "\",\"sys_mod_count\":\"" + version + "\",\"state\":\"" + state + "\",\"claimed_by\":\"\"}";
	}

	private static Map<String, String> query(TestServer.Request request)
	{
		if (request.rawQuery() == null) return Map.of();
		return Arrays.stream(request.rawQuery().split("&")).map(part -> part.split("=", 2))
				.collect(Collectors.toMap(kv -> URLDecoder.decode(kv[0], StandardCharsets.UTF_8),
						kv -> kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : ""));
	}

	@Test
	void readWithAttachmentsAndLazyDownload() throws Exception
	{
		server.on("/api/now/table/incident/a1", request -> Reply.json(200, "{\"result\":" + record("a1", 1, "2") + "}"));
		server.on("/api/now/attachment", request -> Reply.json(200, "{\"result\":[" + ATTACHMENT + "]}"));
		server.on("/api/now/attachment/f1/file", request -> new Reply(200, Map.of("Content-Type", "text/plain"), "hello".getBytes(StandardCharsets.UTF_8), 0));

		CoreItem item = connector.read(ItemQuery.of("incident").withAttachments(), "a1");

		AttachmentAttribute attachment = item.getAttachments().iterator().next();
		assertEquals("attachment:f1", attachment.getName());
		assertEquals("log.txt", attachment.getFileName());
		assertEquals(5, attachment.getContentSize());
		assertFalse(attachment.isNew());
		assertEquals("table_name=incident^table_sys_id=a1^ORDERBYsys_created_on^ORDERBYsys_id",
				query(server.requests("/api/now/attachment").get(0)).get("sysparm_query"));
		assertTrue(server.requests("/api/now/attachment/f1/file").isEmpty());

		try (InputStream in = attachment.getContent().openStream())
		{
			assertEquals("hello", new String(in.readAllBytes(), StandardCharsets.UTF_8));
		}
		assertEquals("*/*", server.requests("/api/now/attachment/f1/file").get(0).header("Accept"));
	}

	@Test
	void readWithoutAttachmentsMakesNoExtraCall()
	{
		server.on("/api/now/table/incident/a1", request -> Reply.json(200, "{\"result\":" + record("a1", 1, "2") + "}"));

		assertTrue(connector.read("incident", "a1").getAttachments().isEmpty());
		assertTrue(server.requests("/api/now/attachment").isEmpty());
	}

	@Test
	void searchLoadsAttachmentsOfThePageInOneCall()
	{
		server.on("/api/now/table/incident", request -> Reply.json(200, "{\"result\":[" + record("a1", 1, "2") + "," + record("a2", 1, "2") + "]}"));
		server.on("/api/now/attachment", request -> Reply.json(200, "{\"result\":[" + ATTACHMENT + "]}"));

		List<CoreItem> items = connector.search(ItemQuery.of("incident").withAttachments()).items();

		assertEquals(1, items.get(0).getAttachments().size());
		assertEquals(0, items.get(1).getAttachments().size());
		assertEquals(1, server.requests("/api/now/attachment").size());
		assertTrue(query(server.requests("/api/now/attachment").get(0)).get("sysparm_query").contains("table_sys_idINa1,a2"));
	}

	@Test
	void createUploadsAttachmentsAfterTheRecord()
	{
		server.on("/api/now/table/incident", request -> Reply.json(201, "{\"result\":" + record("a1", 0, "1") + "}"));
		server.on("/api/now/attachment/file", request -> Reply.json(201, "{\"result\":" + ATTACHMENT + "}"));

		CoreItem item = CoreItem.of("incident").set("short_description", "x");
		item.addAttachment("log.txt", AttachmentContent.ofBytes("hello".getBytes(StandardCharsets.UTF_8), null));

		connector.create(item);

		TestServer.Request upload = server.requests("/api/now/attachment/file").get(0);
		assertEquals(Map.of("table_name", "incident", "table_sys_id", "a1", "file_name", "log.txt"), query(upload));
		assertEquals("text/plain", upload.header("Content-Type"));
		assertEquals("hello", upload.bodyText());

		AttachmentAttribute stored = item.getAttachments().iterator().next();
		assertEquals("attachment:f1", stored.getName());
		assertFalse(stored.isNew());
	}

	@Test
	void failedUploadIsPartialFailure()
	{
		server.on("/api/now/table/incident", request -> Reply.json(201, "{\"result\":" + record("a1", 0, "1") + "}"));
		server.on("/api/now/attachment/file", request -> Reply.json(500, "{\"error\":{\"message\":\"Failed to create attachment\"}}"));

		CoreItem item = CoreItem.of("incident").set("short_description", "x");
		item.addAttachment("log.txt", AttachmentContent.ofBytes(new byte[3], "text/plain"));

		PartialFailureException e = assertThrows(PartialFailureException.class, () -> connector.create(item));
		assertEquals("a1", e.getResult().getId());
		assertEquals(1, e.getFailures().size());
		assertTrue(item.getAttachments().iterator().next().isNew());
	}

	@Test
	void updateAddsAndDeletesAttachmentsWithoutPatch()
	{
		server.on("/api/now/table/incident/a1", request -> Reply.json(200, "{\"result\":" + record("a1", 1, "2") + "}"));
		server.on("/api/now/attachment", request -> Reply.json(200, "{\"result\":[" + ATTACHMENT + "]}"));
		server.on("/api/now/attachment/f1", request -> Reply.status(204));
		server.on("/api/now/attachment/file", request -> Reply.json(201, "{\"result\":" + ATTACHMENT.replace("f1", "f2").replace("log.txt", "new.txt") + "}"));

		CoreItem item = connector.read(ItemQuery.of("incident").withAttachments(), "a1");
		item.removeAttachment(item.getAttachments().iterator().next());
		item.addAttachment("new.txt", AttachmentContent.ofBytes(new byte[1], null));

		connector.update(item);

		assertEquals(1, server.requests("/api/now/table/incident/a1").size());
		assertEquals("DELETE", server.requests("/api/now/attachment/f1").get(0).method());
		assertEquals(List.of("attachment:f2"), item.getAttachments().stream().map(AttachmentAttribute::getName).collect(Collectors.toList()));
	}

	@Test
	void failedDeleteKeepsAttachmentForRetry()
	{
		server.on("/api/now/table/incident/a1", request -> Reply.json(200, "{\"result\":" + record("a1", 1, "2") + "}"));
		server.on("/api/now/attachment", request -> Reply.json(200, "{\"result\":[" + ATTACHMENT + "]}"));
		server.on("/api/now/attachment/f1", request -> Reply.json(403, "{\"error\":{\"message\":\"ACL\"}}"));

		CoreItem item = connector.read(ItemQuery.of("incident").withAttachments(), "a1");
		item.removeAttachment(item.getAttachments().iterator().next());

		assertThrows(PartialFailureException.class, () -> connector.update(item));
		assertTrue(item.getAllAttachments().iterator().next().isRemoved());
	}

	@Test
	void updateIfConditionNoLongerHolds()
	{
		server.on("/api/now/table/ecc_queue", request -> Reply.json(200, "{\"result\":[]}"));

		CoreItem item = CoreItem.of("ecc_queue");
		item.setSystemFields("e1", null, null, null, null, 3L, null);
		item.set("state", "processing");

		assertNull(connector.updateIf(item, Criteria.eq("state", "ready")));
		assertEquals("sys_id=e1^state=ready^ORDERBYsys_id", query(server.requests("/api/now/table/ecc_queue").get(0)).get("sysparm_query"));
		assertTrue(server.requests("/api/now/table/ecc_queue/e1").isEmpty());
	}

	@Test
	void updateIfSucceeds()
	{
		server.on("/api/now/table/ecc_queue", request -> Reply.json(200, "{\"result\":[" + record("e1", 3, "ready") + "]}"));
		server.on("/api/now/table/ecc_queue/e1", request -> Reply.json(200, "{\"result\":{\"sys_id\":\"e1\",\"sys_mod_count\":\"4\",\"state\":\"processing\",\"claimed_by\":\"node-1\"}}"));

		CoreItem item = claim();

		assertNotNull(connector.updateIf(item, Criteria.eq("state", "ready")));
		assertEquals(4L, item.getVersion());

		List<TestServer.Request> calls = server.requests("/api/now/table/ecc_queue/e1");
		assertEquals("PATCH", calls.get(0).method());
		assertEquals("GET", calls.get(1).method());
		assertTrue(query(calls.get(1)).get("sysparm_fields").contains("claimed_by"));
	}

	@Test
	void updateIfDetectsConcurrentWriterByVersion()
	{
		server.on("/api/now/table/ecc_queue", request -> Reply.json(200, "{\"result\":[" + record("e1", 3, "ready") + "]}"));
		server.on("/api/now/table/ecc_queue/e1", request -> Reply.json(200, "{\"result\":{\"sys_id\":\"e1\",\"sys_mod_count\":\"5\",\"state\":\"processing\",\"claimed_by\":\"node-1\"}}"));

		ConflictException e = assertThrows(ConflictException.class, () -> connector.updateIf(claim(), Criteria.eq("state", "ready")));
		assertEquals(4L, e.getExpectedVersion());
		assertEquals(5L, e.getActualVersion());
	}

	@Test
	void updateIfDetectsOverwrittenValues()
	{
		AtomicReference<Integer> calls = new AtomicReference<>(0);
		server.on("/api/now/table/ecc_queue", request -> Reply.json(200, "{\"result\":[" + record("e1", 3, "ready") + "]}"));
		server.on("/api/now/table/ecc_queue/e1", request -> {
			calls.set(calls.get() + 1);
			String owner = calls.get() == 1 ? "node-1" : "node-2";
			return Reply.json(200, "{\"result\":{\"sys_id\":\"e1\",\"sys_mod_count\":\"" + (calls.get() == 1 ? 4 : 5) + "\",\"state\":\"processing\",\"claimed_by\":\"" + owner + "\"}}");
		});

		ConflictException e = assertThrows(ConflictException.class, () -> connector.updateIf(claim(), Criteria.eq("state", "ready")));
		assertTrue(e.getMessage().contains("claimed_by"));
	}

	private static CoreItem claim()
	{
		CoreItem item = CoreItem.of("ecc_queue");
		item.setSystemFields("e1", null, null, null, null, 3L, null);
		return item.set("state", "processing").set("claimed_by", "node-1");
	}
}
