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
import org.smeasy.core.api.SMEasy;
import org.smeasy.core.api.config.AuthConfig;
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.config.RetryPolicy;
import org.smeasy.core.api.exception.*;
import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.query.Criteria;
import org.smeasy.core.api.query.ItemPage;
import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.core.api.query.SysAttr;
import org.smeasy.core.api.schema.AttributeDefinition.EnumMode;
import org.smeasy.core.api.schema.AttributeDefinition;
import org.smeasy.core.api.schema.AttributeType;
import org.smeasy.core.api.schema.ItemType;
import org.smeasy.core.http.HttpConnector;
import org.smeasy.core.http.InvokeRequest;
import org.smeasy.core.http.InvokeResponse;
import org.smeasy.core.http.Json;
import org.smeasy.core.http.TestServer.Reply;
import org.smeasy.core.http.TestServer;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class ServiceNowConnectorTest
{
	private static final String INCIDENT = "{\"sys_id\":\"a1\",\"number\":\"INC0010001\",\"sys_class_name\":\"incident\","
			+ "\"sys_created_on\":\"2026-11-29 18:30:00\",\"sys_created_by\":\"admin\",\"sys_updated_on\":\"2026-11-29 18:35:00\","
			+ "\"sys_updated_by\":\"pontis\",\"sys_mod_count\":\"2\",\"state\":\"2\",\"active\":\"true\",\"short_description\":\"Printer down\","
			+ "\"caller_id\":{\"link\":\"https://x/api/now/table/sys_user/u1\",\"value\":\"u1\"},\"opened_at\":\"2026-11-29 18:30:00\"}";

	private TestServer server;
	private ServiceNowConnector connector;

	@BeforeEach
	void start() throws Exception
	{
		server = new TestServer();
		connector = ServiceNowConnector.create(config(AuthConfig.basic("admin", "pw")).build());
	}

	@AfterEach
	void stop()
	{
		connector.close();
		server.close();
	}

	private ConnectorConfig.Builder config(AuthConfig auth)
	{
		ConnectorConfig.Builder builder = ConnectorConfig.builder().name("pdi").type("snow").url(server.url())
				.timeout(Duration.ofSeconds(5)).retry(new RetryPolicy(2, Duration.ZERO, 1.0)).extra("check.attributes", "false");
		builder.auth(auth);
		return builder;
	}

	private static Map<String, String> query(TestServer.Request request)
	{
		if (request.rawQuery() == null) return Map.of();
		return java.util.Arrays.stream(request.rawQuery().split("&")).map(part -> part.split("=", 2))
				.collect(Collectors.toMap(kv -> URLDecoder.decode(kv[0], StandardCharsets.UTF_8),
						kv -> kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : ""));
	}

	private void metadata()
	{
		server.on("/api/now/table/sys_db_object", request -> {
			String q = query(request).get("sysparm_query");
			if (q.equals("name=incident")) return Reply.json(200, "{\"result\":[{\"name\":\"incident\",\"label\":\"Incident\",\"super_class.name\":\"task\",\"ws_access\":\"true\"}]}");
			if (q.equals("name=task")) return Reply.json(200, "{\"result\":[{\"name\":\"task\",\"label\":\"Task\",\"super_class.name\":\"\",\"ws_access\":\"true\"}]}");
			if (q.equals("name=sys_hidden")) return Reply.json(200, "{\"result\":[{\"name\":\"sys_hidden\",\"label\":\"Hidden\",\"super_class.name\":\"\",\"ws_access\":\"false\"}]}");
			return Reply.json(200, "{\"result\":[]}");
		});
		server.on("/api/now/table/sys_dictionary", request -> Reply.json(200, "{\"result\":["
				+ "{\"name\":\"task\",\"element\":\"state\",\"column_label\":\"State\",\"internal_type\":\"integer\",\"max_length\":\"40\",\"mandatory\":\"false\",\"read_only\":\"false\",\"reference\":\"\",\"choice\":\"3\",\"sys_id\":\"d1\"},"
				+ "{\"name\":\"task\",\"element\":\"short_description\",\"column_label\":\"Short description\",\"internal_type\":\"string\",\"max_length\":\"160\",\"mandatory\":\"false\",\"read_only\":\"false\",\"reference\":\"\",\"choice\":\"0\",\"sys_id\":\"d2\"},"
				+ "{\"name\":\"incident\",\"element\":\"caller_id\",\"column_label\":\"Caller\",\"internal_type\":\"reference\",\"max_length\":\"32\",\"mandatory\":\"true\",\"read_only\":\"false\",\"reference\":\"sys_user\",\"choice\":\"0\",\"sys_id\":\"d3\"},"
				+ "{\"name\":\"task\",\"element\":\"opened_at\",\"column_label\":\"Opened\",\"internal_type\":\"glide_date_time\",\"max_length\":\"40\",\"mandatory\":\"false\",\"read_only\":\"false\",\"reference\":\"\",\"choice\":\"0\",\"sys_id\":\"d4\"},"
				+ "{\"name\":\"task\",\"element\":\"sys_id\",\"column_label\":\"Sys ID\",\"internal_type\":\"GUID\",\"max_length\":\"32\",\"mandatory\":\"false\",\"read_only\":\"true\",\"reference\":\"\",\"choice\":\"0\",\"sys_id\":\"d5\"},"
				+ "{\"name\":\"task\",\"element\":\"business_stc\",\"column_label\":\"Business resolve time\",\"internal_type\":\"custom_x\",\"internal_type.scalar_type\":\"integer\",\"max_length\":\"40\",\"mandatory\":\"false\",\"read_only\":\"true\",\"reference\":\"\",\"choice\":\"0\",\"sys_id\":\"d6\"}]}"));
		server.on("/api/now/table/sys_dictionary_override", request -> Reply.json(200, "{\"result\":["
				+ "{\"name\":\"incident\",\"element\":\"short_description\",\"mandatory_override\":\"true\",\"mandatory\":\"true\",\"read_only_override\":\"false\",\"read_only\":\"false\"}]}"));
		server.on("/api/now/table/sys_choice", request -> Reply.json(200, "{\"result\":["
				+ "{\"name\":\"incident\",\"element\":\"state\",\"value\":\"1\",\"label\":\"New\",\"sequence\":\"1\",\"dependent_value\":\"\"},"
				+ "{\"name\":\"incident\",\"element\":\"state\",\"value\":\"2\",\"label\":\"In Progress\",\"sequence\":\"2\",\"dependent_value\":\"\"},"
				+ "{\"name\":\"task\",\"element\":\"state\",\"value\":\"-5\",\"label\":\"Pending\",\"sequence\":\"1\",\"dependent_value\":\"\"}]}"));
	}

	@Test
	void keysComeFromTheDisplayFieldOfTheDictionary()
	{
		metadata();
		server.on("/api/now/table/sys_dictionary", request -> Reply.json(200, "{\"result\":["
				+ "{\"name\":\"task\",\"element\":\"number\",\"column_label\":\"Number\",\"internal_type\":\"string\",\"display\":\"true\",\"sys_id\":\"d7\"},"
				+ "{\"name\":\"task\",\"element\":\"state\",\"column_label\":\"State\",\"internal_type\":\"integer\",\"sys_id\":\"d1\"},"
				+ "{\"name\":\"incident\",\"element\":\"caller_id\",\"column_label\":\"Caller\",\"internal_type\":\"reference\",\"sys_id\":\"d3\"}]}"));
		server.on("/api/now/table/incident/a1", request -> Reply.json(200, "{\"result\":" + INCIDENT + "}"));

		CoreItem item = connector.read(ItemQuery.of("incident").select("state").withKeys(), "a1");

		assertEquals("INC0010001", item.getDisplayKey(), "display field of task, inherited by incident");
		assertEquals("number", item.getDisplayKeyAttribute());
		assertTrue(item.getLinkedKeys().isEmpty(), "no linked keys unless configured");
		assertTrue(List.of(query(server.requests("/api/now/table/incident/a1").get(0)).get("sysparm_fields").split(",")).contains("number"),
				"the display field is read even when not selected");

		ServiceNowConnector configured = ServiceNowConnector.create(config(AuthConfig.basic("admin", "pw"))
				.extra("keys.display.incident", "caller_id").extra("keys.linked", "caller:caller_id, missing:u_none").build());
		CoreItem other = configured.read("incident", "a1");
		assertEquals("u1", other.getDisplayKey(), "configured keys are read without withKeys()");
		assertEquals(Map.of("caller", "u1"), other.getLinkedKeys(), "fields the table does not have are left out");
		configured.close();
	}

	@Test
	void readMapsSystemFieldsAndRawValues()
	{
		server.on("/api/now/table/incident/a1", request -> Reply.json(200, "{\"result\":" + INCIDENT + "}"));

		CoreItem item = connector.read("incident", "a1");

		assertEquals("a1", item.getId());
		assertNull(item.getDisplayKey(), "keys only when asked for or configured");
		assertEquals("incident", item.getActualType());
		assertEquals(Instant.parse("2026-11-29T18:30:00Z"), item.getCreatedOn());
		assertEquals("pontis", item.getModifiedBy());
		assertEquals(2L, item.getVersion());
		assertEquals(2L, item.getLong("state"));
		assertEquals(Boolean.TRUE, item.getBoolean("active"));
		assertEquals("u1", item.getRaw("caller_id"));
		assertEquals(Instant.parse("2026-11-29T18:30:00Z"), item.getInstant("opened_at"));
		assertNull(item.getAttribute("sys_id"));
		assertTrue(item.getModifiedAttributes().isEmpty());

		Map<String, String> query = query(server.requests("/api/now/table/incident/a1").get(0));
		assertEquals("false", query.get("sysparm_display_value"));
		assertEquals("true", query.get("sysparm_exclude_reference_link"));
		assertFalse(query.containsKey("sysparm_fields"));
	}

	@Test
	void readWithSelectionAndDisplayValues()
	{
		server.on("/api/now/table/incident/a1", request -> Reply.json(200,
				"{\"result\":{\"sys_id\":\"a1\",\"state\":{\"value\":\"2\",\"display_value\":\"In Progress\"},"
						+ "\"caller_id\":{\"value\":\"u1\",\"display_value\":\"Abel Tuter\"}}}"));

		CoreItem item = connector.read(ItemQuery.of("incident").select("state", "caller_id").withDisplayValues(), "a1");

		assertEquals("2", item.getRaw("state"));
		assertEquals("In Progress", item.getLabel("state"));
		assertEquals("u1", item.getRaw("caller_id"));
		assertEquals("Abel Tuter", item.getAttribute("caller_id").getDisplayValue());

		Map<String, String> query = query(server.requests("/api/now/table/incident/a1").get(0));
		assertEquals("all", query.get("sysparm_display_value"));
		assertTrue(query.get("sysparm_fields").contains("sys_id"));
		assertTrue(List.of(query.get("sysparm_fields").split(",")).containsAll(List.of("sys_id", "sys_mod_count", "state", "caller_id")));
	}

	@Test
	void readMissingRecordIsEmpty()
	{
		server.on("/api/now/table/incident/zz", request -> Reply.json(404, "{\"error\":{\"message\":\"No Record found\",\"detail\":\"Record doesn't exist or ACL restricts the record retrieval\"},\"status\":\"failure\"}"));

		assertNull(connector.read("incident", "zz"));
	}

	@Test
	void searchPagingAndTotal()
	{
		server.on("/api/now/table/incident", request -> Reply.json(200, "{\"result\":[" + INCIDENT + "," + INCIDENT.replace("\"a1\"", "\"a2\"") + "]}")
				.withHeader("X-Total-Count", "5"));

		ItemQuery query = ItemQuery.of("incident").where(Criteria.eq("active", true)).orderByDesc(SysAttr.CREATED_ON.attribute());
		ItemPage<CoreItem> page = connector.search(query.limit(2).withTotal());

		assertEquals(2, page.items().size());
		assertEquals(5L, page.total());
		assertTrue(page.hasNext());

		Map<String, String> params = query(server.requests("/api/now/table/incident").get(0));
		assertEquals("active=true^ORDERBYDESCsys_created_on^ORDERBYsys_id", params.get("sysparm_query"));
		assertEquals("2", params.get("sysparm_limit"));
		assertEquals("0", params.get("sysparm_offset"));
		assertEquals("false", params.get("sysparm_no_count"));
	}

	@Test
	void streamFetchesPagesLazily()
	{
		connector = ServiceNowConnector.create(config(AuthConfig.basic("admin", "pw")).pageSize(2).build());
		server.on("/api/now/table/incident", request -> {
			String offset = query(request).get("sysparm_offset");
			if (offset.equals("0")) return Reply.json(200, "{\"result\":[" + INCIDENT + "," + INCIDENT.replace("\"a1\"", "\"a2\"") + "]}");
			return Reply.json(200, "{\"result\":[" + INCIDENT.replace("\"a1\"", "\"a3\"") + "]}");
		});

		List<String> first = connector.stream(ItemQuery.of("incident")).limit(1).map(CoreItem::getId).collect(Collectors.toList());
		assertEquals(List.of("a1"), first);
		assertEquals(1, server.requests("/api/now/table/incident").size());

		List<String> all = connector.stream(ItemQuery.of("incident")).map(CoreItem::getId).collect(Collectors.toList());
		assertEquals(List.of("a1", "a2", "a3"), all);
		assertEquals("true", query(server.requests("/api/now/table/incident").get(1)).get("sysparm_no_count"));
	}

	@Test
	void nativeQuery()
	{
		server.on("/api/now/table/incident", request -> Reply.json(200, "{\"result\":[]}"));

		connector.search(ItemQuery.nativeQuery("incident", "active=true^ORDERBYnumber"));

		assertEquals("active=true^ORDERBYnumber^ORDERBYsys_id", query(server.requests("/api/now/table/incident").get(0)).get("sysparm_query"));
	}

	@Test
	void pageSizeIsLimited()
	{
		assertThrows(IllegalArgumentException.class, () -> connector.search(ItemQuery.of("incident").limit(5000)));
	}

	@Test
	void count()
	{
		server.on("/api/now/stats/incident", request -> Reply.json(200, "{\"result\":{\"stats\":{\"count\":\"42\"}}}"));

		assertEquals(42, connector.count(ItemQuery.of("incident").where(Criteria.eq("active", true))));
		Map<String, String> params = query(server.requests("/api/now/stats/incident").get(0));
		assertEquals("active=true", params.get("sysparm_query"));
		assertEquals("true", params.get("sysparm_count"));
	}

	@Test
	void createSendsModifiedAttributesAndIsNotRetried()
	{
		server.onSequence("/api/now/table/incident", Reply.json(201, "{\"result\":" + INCIDENT + "}"));

		CoreItem item = CoreItem.of("incident").set("short_description", "Printer down").set("opened_at", Instant.parse("2026-11-29T18:30:00Z"))
				.set("caller_id", "u1");
		CoreItem created = connector.create(item);

		assertSame(item, created);
		assertEquals("a1", created.getId());
		assertTrue(created.getModifiedAttributes().isEmpty());

		TestServer.Request request = server.requests("/api/now/table/incident").get(0);
		assertEquals("POST", request.method());
		JsonNode body = Json.parse(request.body());
		assertEquals("Printer down", body.get("short_description").asText());
		assertEquals("2026-11-29 18:30:00", body.get("opened_at").asText());
		assertEquals("u1", body.get("caller_id").asText());
		assertEquals(3, body.size());

		server.onSequence("/api/now/table/problem", Reply.status(503), Reply.json(201, "{\"result\":{}}"));
		assertThrows(ServerException.class, () -> connector.create(CoreItem.of("problem").set("x", "1")));
		assertEquals(1, server.requests("/api/now/table/problem").size());
	}

	@Test
	void updateSendsOnlyModifiedAttributes()
	{
		server.on("/api/now/table/incident/a1", request -> request.method().equals("PATCH")
				? Reply.json(200, "{\"result\":" + INCIDENT.replace("\"state\":\"2\"", "\"state\":\"6\"") + "}")
				: Reply.json(200, "{\"result\":" + INCIDENT + "}"));

		CoreItem item = connector.read("incident", "a1");
		assertSame(item, connector.update(item));
		assertEquals(1, server.requests("/api/now/table/incident/a1").size());

		item.set("state", 6);
		connector.save(item);

		TestServer.Request patch = server.requests("/api/now/table/incident/a1").get(1);
		assertEquals("PATCH", patch.method());
		assertEquals("{\"state\":\"6\"}", patch.bodyText());
		assertEquals(6L, item.getLong("state"));
		assertFalse(item.getAttribute("state").isModified());
	}

	@Test
	void deleteMissingRecord()
	{
		server.on("/api/now/table/incident/zz", request -> Reply.json(404, "{\"error\":{\"message\":\"No Record found\"},\"status\":\"failure\"}"));

		ItemNotFoundException e = assertThrows(ItemNotFoundException.class, () -> connector.delete("incident", "zz"));
		assertEquals("[snow:pdi] delete incident: 404 Record not found – No Record found", e.getMessage());
	}

	@Test
	void describeBuildsTypeAndCaches()
	{
		metadata();

		ItemType type = connector.describe("incident");
		assertEquals(List.of("incident", "task"), type.hierarchy());
		assertEquals("Incident", type.label());

		AttributeDefinition state = type.attribute("state");
		assertEquals(AttributeType.INTEGER, state.type());
		assertEquals(EnumMode.DROPDOWN_WITHOUT_NONE, state.options().mode());
		assertEquals(List.of("New", "In Progress"), state.options().options().stream().map(o -> o.label()).collect(Collectors.toList()));

		AttributeDefinition caller = type.attribute("caller_id");
		assertEquals(AttributeType.REFERENCE, caller.type());
		assertEquals("sys_user", caller.referenceTarget());
		assertTrue(caller.mandatory());

		assertTrue(type.attribute("short_description").mandatory());
		assertEquals(AttributeType.INTEGER, type.attribute("business_stc").type());
		assertNull(type.attribute("short_description").options());

		connector.describe("incident");
		assertEquals(2, server.requests("/api/now/table/sys_db_object").size());
		assertEquals(1, server.requests("/api/now/table/sys_dictionary").size());
	}

	@Test
	void newItemValidatesAndPrepopulates()
	{
		metadata();

		CoreItem item = connector.newItem("incident");
		assertNotNull(item.getAttribute("state").getDefinition());
		assertNull(item.getAttribute("sys_id"));
		assertTrue(item.getModifiedAttributes().isEmpty());

		ValidationException e = assertThrows(ValidationException.class, () -> connector.create(item));
		assertEquals(List.of("caller_id", "short_description"), e.getFieldErrors().stream().map(f -> f.attribute()).sorted().collect(Collectors.toList()));

		assertThrows(ItemTypeNotFoundException.class, () -> connector.newItem("unknown_table"));
		assertThrows(NotSupportedException.class, () -> connector.newItem("sys_hidden"));
	}

	@Test
	void unknownAttributesAreRejectedBeforeTheSearch()
	{
		// the probe asks for the fields of the criteria: ServiceNow returns the known ones only
		server.on("/api/now/table/incident", request -> Reply.json(200, "{\"result\":[{\"state\":\"2\",\"active\":\"true\"}]}"));
		ServiceNowConnector checked = ServiceNowConnector.create(ConnectorConfig.builder().name("pdi").type("snow").url(server.url())
				.auth(AuthConfig.basic("admin", "pw")).timeout(Duration.ofSeconds(5)).build());

		ValidationException e = assertThrows(ValidationException.class, () -> checked.count(ItemQuery.of("incident").where(Criteria.or(Criteria.eq("stateI", 1), Criteria.eq("state", 2)))));
		assertTrue(e.getMessage().contains("stateI"), e.getMessage());
		assertTrue(server.requests("/api/now/stats/incident").isEmpty(), "ServiceNow would ignore the unknown field: not sent");
		assertTrue(server.requests("/api/now/table/sys_dictionary").isEmpty(), "no table description: one small call");
		Map<String, String> probe = query(server.requests("/api/now/table/incident").get(0));
		assertEquals("stateI,state", probe.get("sysparm_fields"));
		assertEquals("1", probe.get("sysparm_limit"));

		server.on("/api/now/stats/incident", request -> Reply.json(200, "{\"result\":{\"stats\":{\"count\":\"7\"}}}"));
		assertEquals(7, checked.count(ItemQuery.of("incident").where(Criteria.and(Criteria.eq("active", true), Criteria.eq("$createdBy", "admin")))),
				"known fields (system fields are not checked)");
		checked.close();
	}

	@Test
	void unknownAttributesAreRejectedWhenDescribed()
	{
		metadata();
		connector.describe("incident");

		assertThrows(ValidationException.class, () -> connector.search(ItemQuery.of("incident").where(Criteria.eq("stat", 2))));
		assertTrue(server.requests("/api/now/table/incident").isEmpty());
	}

	@Test
	void mergeUpdatesExistingRecord()
	{
		server.on("/api/now/table/incident", request -> Reply.json(200, "{\"result\":[" + INCIDENT + "]}"));
		server.on("/api/now/table/incident/a1", request -> Reply.json(200, "{\"result\":" + INCIDENT + "}"));

		CoreItem item = CoreItem.of("incident").set("correlation_id", "EXT-1").set("short_description", "Updated");
		connector.merge(item, "correlation_id");

		assertEquals("correlation_id=EXT-1^ORDERBYsys_id", query(server.requests("/api/now/table/incident").get(0)).get("sysparm_query"));
		assertEquals("PATCH", server.requests("/api/now/table/incident/a1").get(0).method());
	}

	@Test
	void basicAuthHintOn401()
	{
		server.on("/api/now/table/incident/a1", request -> Reply.json(401, "{\"error\":{\"message\":\"User is not authenticated\"},\"status\":\"failure\"}"));

		AuthenticationException e = assertThrows(AuthenticationException.class, () -> connector.read("incident", "a1"));
		assertTrue(e.getMessage().contains("snc_basic_auth_api_access"));
	}

	@Test
	void invalidTableAndBusinessRule()
	{
		server.on("/api/now/table/nope", request -> Reply.json(400, "{\"error\":{\"message\":\"Invalid table nope\",\"detail\":null},\"status\":\"failure\"}"));
		server.on("/api/now/table/incident", request -> Reply.json(403, "{\"error\":{\"message\":\"Operation Failed\",\"detail\":\"Data Policy Exception: Short description is mandatory\"},\"status\":\"failure\"}"));

		assertThrows(ItemTypeNotFoundException.class, () -> connector.search(ItemQuery.of("nope")));
		ValidationException e = assertThrows(ValidationException.class, () -> connector.create(CoreItem.of("incident").set("x", 1)));
		assertTrue(e.getFieldErrors().get(0).message().contains("Data Policy"));
	}

	@Test
	void oauthAndInvoke()
	{
		server.on("/oauth_token.do", request -> Reply.json(200, "{\"access_token\":\"tok\",\"token_type\":\"Bearer\",\"expires_in\":1799}"));
		server.on("/api/x_pontis/v1/sync/42", request -> "Bearer tok".equals(request.header("Authorization"))
				? Reply.json(409, "{\"result\":{\"status\":\"duplicate\"}}") : Reply.status(401));

		try (HttpConnector oauth = (HttpConnector) SMEasy.connect(config(AuthConfig.oauthClientCredentials(null, "client", "secret", null)).build()))
		{
			InvokeResponse response = oauth.invoke(InvokeRequest.postJson("/api/x_pontis/v1/sync/42", "{\"a\":1}").withQuery("mode", "full"));

			assertEquals(409, response.status());
			assertTrue(response.bodyAsString().contains("duplicate"));
			assertEquals("{\"a\":1}", server.requests("/api/x_pontis/v1/sync/42").get(0).bodyText());
			assertEquals("mode=full", server.requests("/api/x_pontis/v1/sync/42").get(0).rawQuery());
		}
	}

	@Test
	void closedConnectorRejectsCalls()
	{
		connector.close();
		assertThrows(IllegalStateException.class, () -> connector.read("incident", "a1"));
	}

	@Test
	void wrongType()
	{
		assertThrows(ConnectorConfigException.class,
				() -> ServiceNowConnector.create(config(AuthConfig.basic("a", "b")).type("helix").build()));
	}

	@Test
	void itemReadByIdLoadsIntoTheSameInstance()
	{
		server.on("/api/now/table/incident/a1", request -> Reply.json(200, "{\"result\":" + INCIDENT + "}"));

		CoreItem item = CoreItem.of("incident").setId("a1").set("state", "1").set("x_note", "local");
		assertFalse(item.exists());

		assertSame(item, item.read(connector));

		assertTrue(item.exists());
		assertEquals("2", item.getRaw("state"), "server value wins");
		assertFalse(item.getAttribute("state").isModified());
		assertEquals("local", item.get("x_note"), "attributes not returned are left untouched");
		assertTrue(item.getAttribute("x_note").isModified());
	}

	@Test
	void itemReadFindingNothingLeavesTheItemUnchanged()
	{
		server.on("/api/now/table/incident", request -> Reply.json(200, "{\"result\":[]}"));

		CoreItem item = CoreItem.of("incident").set("number", "INC404");
		item.read(connector);

		assertFalse(item.exists());
		assertNull(item.getId());
		assertTrue(item.getAttribute("number").isModified());
	}

	@Test
	void itemReadByExampleIsStrictAndReadFirstIsNot()
	{
		server.on("/api/now/table/incident", request -> Reply.json(200, "{\"result\":[" + INCIDENT + "," + INCIDENT.replace("\"a1\"", "\"a2\"") + "]}"));

		CoreItem strict = CoreItem.of("incident").set("caller_id", "u1");
		assertThrows(ConflictException.class, () -> strict.read(connector));
		assertFalse(strict.exists());
		assertEquals("2", query(server.requests("/api/now/table/incident").get(0)).get("sysparm_limit"));

		CoreItem first = CoreItem.of("incident").set("caller_id", "u1").readFirst(connector);
		assertTrue(first.exists());
		assertEquals("a1", first.getId());

		Map<String, String> params = query(server.requests("/api/now/table/incident").get(1));
		assertEquals("1", params.get("sysparm_limit"));
		assertEquals("caller_id=u1^ORDERBYsys_created_on^ORDERBYsys_id", params.get("sysparm_query"));

		CoreItem latest = CoreItem.of("incident").set("caller_id", "u1").readFirst(connector, ItemQuery.Sort.desc(SysAttr.MODIFIED_ON.attribute()));
		assertTrue(latest.exists());
		assertEquals("caller_id=u1^ORDERBYDESCsys_updated_on^ORDERBYsys_id",
				query(server.requests("/api/now/table/incident").get(2)).get("sysparm_query"));
	}

	@Test
	void itemSearchAndCountByExample()
	{
		server.on("/api/now/table/incident", request -> Reply.json(200, "{\"result\":[" + INCIDENT + "]}"));
		server.on("/api/now/stats/incident", request -> Reply.json(200, "{\"result\":{\"stats\":{\"count\":\"1\"}}}"));

		CoreItem example = CoreItem.of("incident").set("active", true).set("assigned_to", null);

		ItemPage<CoreItem> page = example.search(connector);
		assertEquals(1, page.items().size());
		assertNotSame(example, page.items().get(0));
		assertEquals(1, example.count(connector));
		assertEquals("active=true^assigned_toISEMPTY", query(server.requests("/api/now/stats/incident").get(0)).get("sysparm_query"));

		assertThrows(IllegalStateException.class, () -> CoreItem.of("incident").search(connector));
		assertThrows(IllegalStateException.class, () -> page.items().get(0).count(connector));
	}

	@Test
	void itemOperationsByNativeQueryUseOnlyTheItemName()
	{
		server.on("/api/now/table/incident", request -> Reply.json(200, "{\"result\":[" + INCIDENT + "," + INCIDENT.replace("\"a1\"", "\"a2\"") + "]}"));
		server.on("/api/now/stats/incident", request -> Reply.json(200, "{\"result\":{\"stats\":{\"count\":\"2\"}}}"));

		CoreItem strict = CoreItem.of("incident").set("state", "7");
		assertThrows(ConflictException.class, () -> strict.read(connector, "correlation_id=EXT-1"));
		Map<String, String> params = query(server.requests("/api/now/table/incident").get(0));
		assertEquals("correlation_id=EXT-1^ORDERBYsys_id", params.get("sysparm_query"), "item values are ignored");
		assertEquals("2", params.get("sysparm_limit"));

		CoreItem first = CoreItem.of("incident").readFirst(connector, "active=true^ORDERBYDESCsys_updated_on");
		assertEquals("a1", first.getId());
		assertEquals("active=true^ORDERBYDESCsys_updated_on^ORDERBYsys_created_on^ORDERBYsys_id",
				query(server.requests("/api/now/table/incident").get(1)).get("sysparm_query"), "query order first, then creation time");

		CoreItem holder = CoreItem.of("incident").set("state", "7");
		assertEquals(2, holder.search(connector, "active=true").items().size());
		assertEquals(2, holder.count(connector, "active=true"));
		assertEquals("active=true", query(server.requests("/api/now/stats/incident").get(0)).get("sysparm_query"));
	}

	@Test
	void itemDeleteKeepsValuesAndSaveRecreatesACopy()
	{
		server.on("/api/now/table/incident/a1", request -> "DELETE".equals(request.method())
				? Reply.status(204) : Reply.json(200, "{\"result\":" + INCIDENT + "}"));
		server.on("/api/now/table/incident", request -> Reply.json(201, "{\"result\":" + INCIDENT.replace("\"a1\"", "\"a9\"") + "}"));

		CoreItem item = CoreItem.of("incident").setId("a1").read(connector);
		assertThrows(IllegalStateException.class, () -> CoreItem.of("incident").setId("a1").delete(connector));

		item.delete(connector);
		assertFalse(item.exists());
		assertNull(item.getId());
		assertNull(item.getVersion());
		assertEquals("Printer down", item.get("short_description"));
		assertThrows(IllegalStateException.class, () -> item.delete(connector));

		item.save(connector);
		assertEquals("a9", item.getId());
		JsonNode body = Json.parse(server.requests("/api/now/table/incident").get(0).bodyText());
		assertEquals("Printer down", body.path("short_description").asText(), "create sends every attribute having a value");
		assertEquals("2", body.path("state").asText());
	}

	@Test
	void updateWithoutIdIsRejected()
	{
		assertThrows(IllegalStateException.class, () -> CoreItem.of("incident").set("state", "2").update(connector));
	}
}
