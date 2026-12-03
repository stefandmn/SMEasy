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

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.smeasy.core.api.config.AuthConfig;
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.config.RetryPolicy;
import org.smeasy.core.api.exception.AuthenticationException;
import org.smeasy.core.api.exception.ItemNotFoundException;
import org.smeasy.core.api.exception.ItemTypeNotFoundException;
import org.smeasy.core.api.model.AttachmentAttribute;
import org.smeasy.core.api.model.AttachmentContent;
import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.model.Currency;
import org.smeasy.core.api.query.Criteria;
import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.core.api.schema.AttributeDefinition.EnumMode;
import org.smeasy.core.api.schema.AttributeDefinition;
import org.smeasy.core.api.schema.AttributeType;
import org.smeasy.core.api.schema.ItemType;
import org.smeasy.core.http.Json;
import org.smeasy.core.http.TestServer.Reply;
import org.smeasy.core.http.TestServer;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests against real responses captured on a PDI (anonymized, see src/test/snow and the capture tool
 * {@link org.smeasy.snow.capture.PdiCapture}).
 */
class CapturedResponsesTest
{
	private TestServer server;
	private ServiceNowConnector connector;

	@BeforeEach
	void start() throws Exception
	{
		server = new TestServer();
		connector = ServiceNowConnector.create(ConnectorConfig.builder().name("pdi").type("snow").url(server.url())
				.auth(AuthConfig.basic("user", "pw")).timeout(Duration.ofSeconds(5)).retry(RetryPolicy.disabled()).extra("check.attributes", "false").build());
	}

	@AfterEach
	void stop()
	{
		server.close();
	}

	/**
	 * Load a captured response as server reply.
	 *
	 * @param name fixture name
	 * @return reply
	 */
	static Reply fixture(String name)
	{
		try (InputStream in = CapturedResponsesTest.class.getResourceAsStream("/snow/" + name + ".json"))
		{
			JsonNode entry = Json.mapper().readTree(in);
			Map<String, String> headers = new LinkedHashMap<>();
			entry.path("headers").fields().forEachRemaining(header -> headers.put(header.getKey(), header.getValue().asText()));

			byte[] body = entry.has("body") ? Json.write(entry.get("body")) : entry.path("text").asText("").getBytes(java.nio.charset.StandardCharsets.UTF_8);
			return new Reply(entry.path("status").asInt(), headers, body, 0);
		}
		catch (IOException e)
		{
			throw new java.io.UncheckedIOException(e);
		}
	}

	private static String firstId(String fixture)
	{
		return Json.parse(fixture(fixture).body()).path("result").path(0).path("sys_id").path("value").asText();
	}

	@Test
	void readDisplayValuesAll()
	{
		String id = firstId("incident-display-all");
		server.on("/api/now/table/incident/" + id, request -> {
			JsonNode list = Json.parse(fixture("incident-display-all").body());
			return Reply.json(200, "{\"result\":" + list.path("result").path(0) + "}");
		});

		CoreItem item = connector.read(ItemQuery.of("incident").withDisplayValues(), id);

		assertEquals(id, item.getId());
		assertEquals(Instant.parse("2026-10-30T09:42:59Z"), item.getInstant("opened_at"));
		assertEquals("2026-10-30 10:42:59", item.getAttribute("opened_at").getDisplayValue());
		assertEquals(Duration.ofDays(1), item.getDuration("business_duration"));
		assertEquals("1 Day", item.getAttribute("business_duration").getDisplayValue());
		assertEquals(264417L, item.getLong("calendar_stc"));
		assertEquals(7L, item.getLong("state"));
		assertEquals("Closed", item.getLabel("state"));
		assertEquals(Boolean.FALSE, item.getBoolean("active"));
		assertNotNull(item.getRaw("caller_id"));
		assertEquals(Instant.parse("2026-10-30T09:43:10Z"), item.getCreatedOn());
		assertEquals("INC0000601", item.getRaw("number"));
	}

	@Test
	void referenceLinksAreParsed()
	{
		server.on("/api/now/table/incident", request -> fixture("incident-reference-link"));

		CoreItem item = connector.search(ItemQuery.of("incident")).items().get(0);
		assertEquals(32, item.getRaw("caller_id").length());
		assertEquals(32, item.getRaw("assignment_group").length());
	}

	@Test
	void totalCountAndStats()
	{
		server.on("/api/now/table/incident", request -> fixture("incident-total-count"));
		server.on("/api/now/stats/incident", request -> fixture("stats-incident"));

		assertEquals(67L, connector.search(ItemQuery.of("incident").limit(1).withTotal().select("sys_id")).total());
		assertEquals(67, connector.count(ItemQuery.of("incident")));
	}

	@Test
	void describeFromRealMetadata()
	{
		server.on("/api/now/table/sys_db_object", request -> request.rawQuery().contains("name%3Dincident") ? fixture("hierarchy-incident") : fixture("hierarchy-task"));
		server.on("/api/now/table/sys_dictionary", request -> fixture("dictionary"));
		server.on("/api/now/table/sys_dictionary_override", request -> fixture("dictionary-override"));
		server.on("/api/now/table/sys_choice", request -> fixture("choices"));

		ItemType type = connector.describe("incident");

		assertEquals(java.util.List.of("incident", "task"), type.hierarchy());
		assertEquals(AttributeType.DURATION, type.attribute("business_duration").type());
		assertEquals(AttributeType.JOURNAL, type.attribute("work_notes").type());
		assertEquals(AttributeType.LIST, type.attribute("watch_list").type());
		assertEquals("sys_user", type.attribute("watch_list").referenceTarget());
		assertEquals(AttributeType.REFERENCE, type.attribute("assignment_group").type());
		assertEquals("sys_user_group", type.attribute("assignment_group").referenceTarget());
		assertEquals(AttributeType.REFERENCE, type.attribute("caller_id").type());
		assertNull(type.attribute("assignment_group").options());

		AttributeDefinition.EnumSpec state = type.attribute("state").options();
		assertEquals(EnumMode.DROPDOWN_WITHOUT_NONE, state.mode());
		assertNotNull(state.find("7"));
		assertTrue(type.attributes().size() > 50);
	}

	@Test
	void currencyRawValueIsTheAmount()
	{
		server.on("/api/now/table/alm_asset", request -> fixture("currency-alm_asset"));

		CoreItem asset = connector.search(ItemQuery.of("alm_asset").select("cost").withDisplayValues()).items().get(0);

		assertEquals(new Currency(new BigDecimal("1799.99"), "USD"), asset.get("cost", Currency.class));
		assertEquals("1799.99", asset.getRaw("cost"));
		assertEquals(new BigDecimal("1799.99"), asset.getDecimal("cost"));
		assertEquals("$1,799.99", asset.getAttribute("cost").getDisplayValue());
		assertTrue(asset.getModifiedAttributes().isEmpty());
	}

	@Test
	void currencyInRawModeHasNoCode()
	{
		server.on("/api/now/table/alm_asset", request -> Reply.json(200, "{\"result\":[{\"sys_id\":\"a\",\"cost\":\"1799.99\"}]}"));

		CoreItem asset = connector.search(ItemQuery.of("alm_asset")).items().get(0);
		assertEquals(new Currency(new BigDecimal("1799.99"), null), asset.get("cost", Currency.class));
	}

	@Test
	void invalidCurrencyDisplayValueKeepsRawValue()
	{
		server.on("/api/now/table/alm_asset", request -> Reply.json(200,
				"{\"result\":[{\"sys_id\":\"a\",\"cost\":{\"value\":\"5\",\"display_value\":\"5\",\"currency_display_value\":\"n/a\"}}]}"));

		CoreItem asset = connector.search(ItemQuery.of("alm_asset").withDisplayValues()).items().get(0);
		assertEquals("5", asset.get("cost"));
	}

	@Test
	void journalRawValueIsEmpty()
	{
		server.on("/api/now/table/incident", request -> {
			JsonNode record = Json.parse(fixture("write-journal-read").body()).path("result");
			return Reply.json(200, "{\"result\":[" + record + "]}");
		});

		CoreItem item = connector.search(ItemQuery.of("incident").select("work_notes").withDisplayValues()).items().get(0);

		String raw = item.getRaw("work_notes");
		assertTrue(raw == null || raw.isEmpty());
		assertTrue(item.getAttribute("work_notes").getDisplayValue().contains("SMEasy capture note"));
	}

	@Test
	void createResponseAndAttachmentUpload()
	{
		server.on("/api/now/table/incident", request -> fixture("write-create"));
		server.on("/api/now/attachment/file", request -> fixture("attachment-upload"));

		CoreItem item = CoreItem.of("incident").set("short_description", "SMEasy capture - safe to delete");
		item.addAttachment("smeasy-capture.txt", AttachmentContent.ofBytes("SMEasy capture".getBytes(java.nio.charset.StandardCharsets.UTF_8), null));

		connector.create(item);

		assertEquals(0L, item.getVersion());
		assertEquals(1L, item.getLong("state"));
		assertTrue(item.getRaw("number").startsWith("INC"));

		AttachmentAttribute attachment = item.getAttachments().iterator().next();
		assertEquals("smeasy-capture.txt", attachment.getFileName());
		assertEquals(14, attachment.getContentSize());
		assertEquals("text/plain", attachment.getContentType());
		assertNotNull(attachment.getCreatedOn());
	}

	@Test
	void attachmentListShape()
	{
		JsonNode list = Json.parse(fixture("attachment-list").body()).path("result");
		String record = list.path(0).path("table_sys_id").asText();

		server.on("/api/now/table/incident/" + record, request -> Reply.json(200, "{\"result\":{\"sys_id\":\"" + record + "\"}}"));
		server.on("/api/now/attachment", request -> fixture("attachment-list"));

		CoreItem item = connector.read(ItemQuery.of("incident").withAttachments(), record);
		assertEquals(1, item.getAttachments().size());
		assertEquals("smeasy-capture.txt", item.getAttachments().iterator().next().getFileName());
	}

	@Test
	void realErrors()
	{
		server.on("/api/now/table/smeasy_no_such_table", request -> fixture("error-invalid-table"));
		server.on("/api/now/table/incident/00000000000000000000000000000000", request -> fixture("error-record-not-found"));

		assertThrows(ItemTypeNotFoundException.class, () -> connector.search(ItemQuery.of("smeasy_no_such_table")));
		assertNull(connector.read("incident", "00000000000000000000000000000000"));
		assertThrows(ItemNotFoundException.class, () -> connector.delete("incident", "00000000000000000000000000000000"));
	}

	@Test
	void real401WithBasicHint()
	{
		server.on("/api/now/table/incident", request -> fixture("error-401-basic"));

		AuthenticationException e = assertThrows(AuthenticationException.class, () -> connector.search(ItemQuery.of("incident")));
		assertEquals("User is not authenticated", e.getNativeMessage());
		assertTrue(e.getMessage().contains("snc_basic_auth_api_access"));
	}

	@Test
	void invalidQueryFieldReturnsWholeTable()
	{
		// documents the ServiceNow behaviour the attribute check protects against
		JsonNode entry = Json.parse(fixture("error-invalid-query-field").body());
		assertEquals(2, entry.path("result").size());
		assertEquals("67", fixture("error-invalid-query-field").headers().get("x-total-count"));
		assertNotNull(Criteria.eq("smeasy_no_such_field", 1));
	}
}
