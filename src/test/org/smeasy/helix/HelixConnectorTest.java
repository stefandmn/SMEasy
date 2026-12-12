package org.smeasy.helix;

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
import org.smeasy.core.api.Connector;
import org.smeasy.core.api.SMEasy;
import org.smeasy.core.api.config.AuthConfig;
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.config.RetryPolicy;
import org.smeasy.core.api.exception.AuthenticationException;
import org.smeasy.core.api.exception.ConflictException;
import org.smeasy.core.api.exception.ConnectorConfigException;
import org.smeasy.core.api.exception.FieldError;
import org.smeasy.core.api.exception.ItemNotFoundException;
import org.smeasy.core.api.exception.ItemTypeNotFoundException;
import org.smeasy.core.api.exception.NotSupportedException;
import org.smeasy.core.api.exception.ValidationException;
import org.smeasy.core.api.model.AttachmentAttribute;
import org.smeasy.core.api.model.AttachmentContent;
import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.query.Criteria;
import org.smeasy.core.api.query.ItemPage;
import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.core.api.query.SysAttr;
import org.smeasy.core.api.schema.AttributeDefinition;
import org.smeasy.core.api.schema.AttributeType;
import org.smeasy.core.api.schema.ItemType;
import org.smeasy.core.http.TestServer.Reply;
import org.smeasy.core.http.TestServer;

import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Helix adapter against a local server. The responses follow the public AR REST documentation; they are not
 * captured from a server yet.
 */
class HelixConnectorTest
{
	private static final String FORM = "SME:Test Form";
	private static final String FORM_PATH = "/api/arsys/v1/entry/" + FORM;
	private static final String FIELDS_PATH = "/api/arsys/v1.0/fields/" + FORM;
	private static final String ENTRY_PATH = FORM_PATH + "/000000000000001";

	private static final String FIELDS = "["
			+ "{\"id\":1,\"name\":\"Request ID\",\"datatype\":\"CHAR\",\"field_option\":\"SYSTEM\",\"limit\":{\"max_length\":15}},"
			+ "{\"id\":2,\"name\":\"Submitter\",\"datatype\":\"CHAR\",\"field_option\":\"REQUIRED\"},"
			+ "{\"id\":3,\"name\":\"Create Date\",\"datatype\":\"TIME\",\"field_option\":\"SYSTEM\"},"
			+ "{\"id\":5,\"name\":\"Last Modified By\",\"datatype\":\"CHAR\",\"field_option\":\"SYSTEM\"},"
			+ "{\"id\":6,\"name\":\"Modified Date\",\"datatype\":\"TIME\",\"field_option\":\"SYSTEM\"},"
			+ "{\"id\":7,\"name\":\"Status\",\"datatype\":\"ENUM\",\"field_option\":\"REQUIRED\",\"limit\":{\"selection_values\":[{\"name\":\"New\",\"id\":0},{\"name\":\"Closed\",\"id\":1}]}},"
			+ "{\"id\":8,\"name\":\"Short Description\",\"datatype\":\"CHAR\",\"field_option\":\"REQUIRED\",\"limit\":{\"max_length\":254}},"
			+ "{\"id\":536870913,\"name\":\"Notes\",\"datatype\":\"CHAR\",\"field_option\":\"OPTIONAL\"},"
			+ "{\"id\":536870914,\"name\":\"Attachment 1\",\"datatype\":\"ATTACHMENT\",\"field_option\":\"OPTIONAL\"},"
			+ "{\"id\":536870915,\"name\":\"Attachment 2\",\"datatype\":\"ATTACHMENT\",\"field_option\":\"OPTIONAL\"},"
			+ "{\"id\":536870916,\"name\":\"Due\",\"datatype\":\"TIME\",\"field_option\":\"OPTIONAL\"},"
			+ "{\"id\":536870917,\"name\":\"Panel\",\"datatype\":\"PAGE\"}]";

	private static final String VALUES = "\"Request ID\":\"000000000000001\",\"Submitter\":\"user\","
			+ "\"Create Date\":\"2026-11-30T10:15:00.000+0000\",\"Last Modified By\":\"user\","
			+ "\"Modified Date\":\"2026-11-30T11:00:00.000+0000\",\"Status\":\"New\",\"Short Description\":\"Printer down\","
			+ "\"Notes\":null,\"Due\":\"2026-12-01T08:00:00.000+0000\",\"Attachment 2\":null,"
			+ "\"Attachment 1\":{\"name\":\"log.txt\",\"sizeBytes\":5}";

	private static final String ENTRY = "{\"values\":{" + VALUES + "},\"_links\":{\"self\":[{\"href\":\"http://h/api/arsys/v1/entry/SME:Test%20Form/000000000000001\"}]}}";

	private TestServer server;
	private HelixConnector connector;
	private final AtomicInteger logins = new AtomicInteger();

	@BeforeEach
	void start() throws Exception
	{
		server = new TestServer();
		server.on("/api/jwt/login", request -> new Reply(200, Map.of("Content-Type", "text/plain"),
				("token-" + logins.incrementAndGet()).getBytes(StandardCharsets.UTF_8), 0));
		server.on("/api/jwt/logout", request -> Reply.status(204));
		server.on(FIELDS_PATH, request -> Reply.json(200, FIELDS));
		connector = HelixConnector.create(config().build());
	}

	@AfterEach
	void stop()
	{
		connector.close();
		server.close();
	}

	private ConnectorConfig.Builder config()
	{
		return ConnectorConfig.builder().name("itsm").type("helix").url(server.url()).auth(AuthConfig.basic("user", "pw"))
				.timeout(Duration.ofSeconds(5)).retry(RetryPolicy.disabled()).extra("keys.display." + FORM, "Short Description");
	}

	private static Map<String, String> query(TestServer.Request request)
	{
		Map<String, String> parameters = new HashMap<>();
		if (request.rawQuery() == null) return parameters;

		for (String pair : request.rawQuery().split("&"))
		{
			int equals = pair.indexOf('=');
			parameters.put(URLDecoder.decode(pair.substring(0, equals), StandardCharsets.UTF_8), URLDecoder.decode(pair.substring(equals + 1), StandardCharsets.UTF_8));
		}

		return parameters;
	}

	private static Reply error(int status, int number, String text)
	{
		return Reply.json(status, "[{\"messageType\":\"ERROR\",\"messageNumber\":" + number + ",\"messageText\":\"" + text
				+ "\",\"messageAppendedText\":\"detail\"}]");
	}

	@Test
	void loginOnceAndSendArJwt()
	{
		server.on(ENTRY_PATH, request -> Reply.json(200, ENTRY));

		connector.read(FORM, "000000000000001");
		connector.read(FORM, "000000000000001");

		assertEquals(1, logins.get());
		String login = server.requests("/api/jwt/login").get(0).bodyText();
		assertTrue(login.contains("username=user") && login.contains("password=pw"));
		assertEquals("AR-JWT token-1", server.requests(ENTRY_PATH).get(0).header("Authorization"));
	}

	@Test
	void rejectedTokenIsRenewedOnce()
	{
		server.onSequence(ENTRY_PATH, error(401, 623, "Authentication failed"), Reply.json(200, ENTRY));

		assertNotNull(connector.read(FORM, "000000000000001"));
		assertEquals(2, logins.get());
		assertEquals("AR-JWT token-2", server.requests(ENTRY_PATH).get(1).header("Authorization"));
	}

	@Test
	void failedLoginAndMissingCredentials()
	{
		server.on("/api/jwt/login", request -> error(401, 623, "Authentication failed"));

		AuthenticationException e = assertThrows(AuthenticationException.class, () -> connector.describe(FORM));
		assertEquals("Authentication failed", e.getNativeMessage());

	}

	@Test
	void oauthTokenFromHelixSsoIsSentAsBearer()
	{
		AtomicInteger tokens = new AtomicInteger();
		server.on("/rsso/oauth2/token", request -> Reply.json(200, "{\"access_token\":\"sso-" + tokens.incrementAndGet()
				+ "\",\"token_type\":\"Bearer\",\"expires_in\":3600}"));
		server.on(ENTRY_PATH, request -> Reply.json(200, ENTRY));
		server.on(FORM_PATH, request -> new Reply(201, Map.of("Location", "http://h" + ENTRY_PATH), new byte[0], 0));

		HelixConnector oauth = HelixConnector.create(config()
				.auth(AuthConfig.oauthClientCredentials(server.url() + "/rsso/oauth2/token", "client", "secret", null)).build());
		oauth.read(FORM, "000000000000001");
		oauth.create(CoreItem.of(FORM).set("Short Description", "x"));
		oauth.close();

		assertEquals(1, tokens.get());
		String token = server.requests("/rsso/oauth2/token").get(0).bodyText();
		assertTrue(token.contains("grant_type=client_credentials"), token);
		assertEquals("Bearer sso-1", server.requests(ENTRY_PATH).get(0).header("Authorization"));
		assertEquals("Bearer sso-1", server.requests(FORM_PATH).get(0).header("Authorization"));
		assertEquals("XMLHttpRequest", server.requests(FORM_PATH).get(0).header("X-Requested-By"));
		assertEquals(0, logins.get(), "no AR-JWT login with OAuth");
		assertTrue(server.requests("/api/jwt/logout").isEmpty(), "no AR-JWT logout with OAuth");

		assertThrows(ConnectorConfigException.class, () -> HelixConnector.create(config().auth(AuthConfig.oauthClientCredentials(null, "c", "s", null)).build()),
				"OAuth needs token.url (Helix SSO)");
	}

	@Test
	void infoReadsTheCentralizedConfiguration()
	{
		String path = "/api/arsys/v1/entry/AR System Configuration Component Setting";
		server.on(path, request -> Reply.json(200, "{\"entries\":[{\"values\":{\"Setting Name\":\"Db-Type\",\"Setting Value\":\"SQL Server\"}},"
				+ "{\"values\":{\"Setting Name\":\"Server-Name\",\"Setting Value\":\"arserver\"}},"
				+ "{\"values\":{\"Setting Name\":\"Db-Password\",\"Setting Value\":\"secret\"}}]}"));

		server.on("/api/arsys/v1/entry/AR System Configuration Setting", request -> Reply.json(200, "{\"entries\":[{\"values\":{\"Value\":\"26.3.00\"}}]}"));

		org.smeasy.core.api.SMEasy.ServerInfo info = connector.info();
		assertEquals("26.3.00", info.version(), "no Server-Version setting: pluginSvrConfigVersion");
		assertEquals("SQL Server", info.database());
		assertEquals("arserver", info.details().get("Server-Name"));
		assertFalse(info.details().containsKey("Db-Password"), "passwords are left out");
		Map<String, String> query = query(server.requests(path).get(0));
		assertEquals("'Component Type' = \"com.bmc.arsys.server\"", query.get("q"));
		assertEquals("values(Setting Name,Setting Value)", query.get("fields"));

		server.on(path, request -> error(404, 303, "Form does not exist on server"));
		assertThrows(NotSupportedException.class, () -> connector.info());

		server.on(path, request -> error(400, 8999, "One of the items specified in the field or value list contains error"));
		assertEquals("AR System (BMC Helix)", connector.info().product(), "another version of the form: the product only");
	}

	@Test
	void infoReadsTheSystemConfigurationFirst()
	{
		String path = "/api/rx/application/systemconfiguration/query";
		server.on(path, request -> Reply.json(200, "[{\"name\":\"VERSION\",\"value\":\"26.3.00 202609161039\",\"id\":\"VERSION\"},"
				+ "{\"name\":\"DB_TYPE\",\"value\":\"PostgreSQL\",\"id\":\"DB_TYPE\"},"
				+ "{\"name\":\"DB_VERSION\",\"value\":\"13.5\",\"id\":\"DB_VERSION\"}]"));

		org.smeasy.core.api.SMEasy.ServerInfo info = connector.info();
		assertEquals("26.3.00", info.version());
		assertEquals("202609161039", info.build());
		assertEquals("PostgreSQL", info.database());
		assertEquals("13.5", info.databaseVersion());
		assertEquals("PostgreSQL", info.details().get("DB_TYPE"));
		String raw = server.requests(path).get(0).rawQuery();
		assertTrue("identifier=VERSION&identifier=DB_TYPE&identifier=DB_VERSION".equals(raw), raw);
		assertTrue(server.requests("/api/arsys/v1/entry/AR System Configuration Component Setting").isEmpty(), "no fallback");
	}

	@Test
	void describeMapsTheDataFields()
	{
		ItemType type = connector.describe(FORM);

		assertNull(type.attribute("Panel"), "non-data fields are skipped");
		assertEquals(AttributeType.DATETIME, type.attribute("Due").type());
		assertEquals(AttributeType.ATTACHMENT, type.attribute("Attachment 1").type());
		assertEquals(Integer.valueOf(254), type.attribute("Short Description").size());
		assertTrue(type.attribute("Short Description").mandatory());
		assertTrue(type.attribute("Create Date").readOnly());

		AttributeDefinition status = type.attribute("Status");
		assertEquals(AttributeType.TEXT, status.type());
		assertEquals("Closed", status.options().find("Closed").label());
		assertEquals(1, status.options().find("Closed").order());

		CoreItem item = connector.newItem(FORM);
		assertNotNull(item.getAttribute("Short Description"));
		assertNull(item.getAttribute("Request ID"), "core fields are system fields");
		assertNull(item.getAttribute("Attachment 1"), "attachment fields are attachments");
		assertEquals(1, server.requests(FIELDS_PATH).size(), "metadata is cached");
	}

	@Test
	void readMapsSystemFieldsAndValues()
	{
		server.on(ENTRY_PATH, request -> Reply.json(200, ENTRY));

		CoreItem item = connector.read(FORM, "000000000000001");

		assertTrue(item.exists());
		assertEquals("000000000000001", item.getId());
		assertEquals(Instant.parse("2026-11-30T10:15:00Z"), item.getCreatedOn());
		assertEquals("user", item.getModifiedBy());
		assertNull(item.getVersion());
		assertEquals("Printer down", item.getDisplayKey());
		assertEquals("New", item.getRaw("Status"));
		assertEquals(Instant.parse("2026-12-01T08:00:00Z"), item.getInstant("Due"));
		assertNull(item.getAttribute("Request ID"));
		assertTrue(item.getAttachments().isEmpty(), "attachments only when asked");
		assertTrue(item.getModifiedAttributes().isEmpty());
	}

	@Test
	void readOfAMissingEntryReturnsNull()
	{
		server.on(FORM_PATH + "/000000000000009", request -> error(404, 302, "Entry does not exist in database"));

		assertNull(connector.read(FORM, "000000000000009"));
	}

	@Test
	void readSelectionAsksForSystemFields()
	{
		server.on(ENTRY_PATH, request -> Reply.json(200, ENTRY));

		connector.read(ItemQuery.of(FORM).select("Notes"), "000000000000001");

		assertEquals("values(Request ID,Submitter,Create Date,Last Modified By,Modified Date,Short Description,Notes)",
				query(server.requests(ENTRY_PATH).get(0)).get("fields"));
	}

	@Test
	void selectionAsksOnlyForTheSystemFieldsOfTheForm()
	{
		String form = "SME:Settings";
		server.on("/api/arsys/v1.0/fields/" + form, request -> Reply.json(200, "["
				+ "{\"id\":1,\"name\":\"Request ID\",\"datatype\":\"CHAR\",\"field_option\":\"SYSTEM\"},"
				+ "{\"id\":7,\"name\":\"Status\",\"datatype\":\"ENUM\",\"field_option\":\"REQUIRED\"},"
				+ "{\"id\":536870913,\"name\":\"Setting Name\",\"datatype\":\"CHAR\",\"field_option\":\"REQUIRED\"}]"));
		server.on("/api/arsys/v1/entry/" + form, request -> Reply.json(200, "{\"entries\":[]}"));

		connector.search(ItemQuery.of(form).select("Setting Name"));

		assertEquals("values(Request ID,Setting Name)", query(server.requests("/api/arsys/v1/entry/" + form).get(0)).get("fields"),
				"a form without Submitter, Create Date, ... (a configuration form): 400 when they are asked for");
	}

	@Test
	void searchTranslatesCriteriaSortAndPaging()
	{
		server.on(FORM_PATH, request -> Reply.json(200, "{\"entries\":[" + ENTRY + "],\"_links\":{}}"));

		ItemPage<CoreItem> page = connector.search(ItemQuery.of(FORM)
				.where(Criteria.and(Criteria.eq("Status", "New"), Criteria.in("Notes", "a\"b", "c"),
						Criteria.or(Criteria.like("Short Description", "print"), Criteria.startsWith("Short Description", "Mon")),
						Criteria.not(Criteria.isEmpty("Due")), Criteria.gt(SysAttr.CREATED_ON.attribute(), Instant.ofEpochSecond(1700000000))))
				.orderByDesc("Modified Date").offset(10).limit(5));

		Map<String, String> parameters = query(server.requests(FORM_PATH).get(0));
		assertEquals("('Status' = \"New\") AND (('Notes' = \"a\"\"b\" OR 'Notes' = \"c\")) AND "
				+ "(('Short Description' LIKE \"%print%\") OR ('Short Description' LIKE \"Mon%\")) AND (NOT ('Due' = $NULL$)) AND "
				+ "('Create Date' > 1700000000)", parameters.get("q"));
		assertEquals("Modified Date.desc,Request ID.asc", parameters.get("sort"));
		assertEquals("10", parameters.get("offset"));
		assertEquals("5", parameters.get("limit"));
		assertEquals(1, page.items().size());
		assertNull(page.total());
	}

	@Test
	void textDatesOnDateTimeFieldsAreSentAsEpochSeconds()
	{
		server.on(FORM_PATH, request -> Reply.json(200, "{\"entries\":[]}"));

		connector.search(ItemQuery.of(FORM).where(Criteria.and(Criteria.gt(SysAttr.CREATED_ON.attribute(), "2023-11-14 22:13:20"),
				Criteria.between("Due", "2023-11-14T22:13:20Z", "2023-11-15"), Criteria.eq("Short Description", "2023-11-14 22:13:20"))));

		assertEquals("('Create Date' > 1700000000) AND (('Due' >= 1700000000 AND 'Due' <= 1700006400)) AND "
				+ "('Short Description' = \"2023-11-14 22:13:20\")", query(server.requests(FORM_PATH).get(0)).get("q"),
				"UTC text, ISO 8601 and a date on date/time fields; a text field keeps the text");
	}

	@Test
	void nativeQueryAndVersion()
	{
		server.on(FORM_PATH, request -> Reply.json(200, "{\"entries\":[]}"));

		assertTrue(connector.search(ItemQuery.nativeQuery(FORM, "'Status' < \"Closed\"")).isEmpty());
		assertEquals("'Status' < \"Closed\"", query(server.requests(FORM_PATH).get(0)).get("q"));

	}

	@Test
	void countPagesThroughTheIds() throws Exception
	{
		connector.close();
		connector = HelixConnector.create(config().pageSize(2).maxPageSize(2).build());
		String id = "{\"values\":{\"Request ID\":\"1\"}}";
		server.onSequence(FORM_PATH, Reply.json(200, "{\"entries\":[" + id + "," + id + "]}"), Reply.json(200, "{\"entries\":[" + id + "]}"));

		assertEquals(3, connector.count(ItemQuery.of(FORM).where(Criteria.eq("Status", "New"))));

		List<TestServer.Request> calls = server.requests(FORM_PATH);
		assertEquals("values(Request ID)", query(calls.get(0)).get("fields"));
		assertEquals("2", query(calls.get(1)).get("offset"));
	}

	@Test
	void createPostsThenReadsTheEntry()
	{
		server.on(FORM_PATH, request -> new Reply(201, Map.of("Location", "http://h/api/arsys/v1/entry/SME:Test%20Form/000000000000001"), new byte[0], 0));
		server.on(ENTRY_PATH, request -> Reply.json(200, ENTRY));

		CoreItem item = connector.create(CoreItem.of(FORM).set("Short Description", "Printer down").set("Status", "New")
				.set("Due", Instant.parse("2026-12-01T08:00:00Z")));

		String body = server.requests(FORM_PATH).get(0).bodyText();
		assertEquals("{\"values\":{\"Short Description\":\"Printer down\",\"Status\":\"New\",\"Due\":\"2026-12-01T08:00:00.000+0000\"}}", body);
		assertEquals("000000000000001", item.getId());
		assertTrue(item.exists());
		assertNotNull(item.getModifiedOn());
	}

	@Test
	void updatePutsTheModifiedValues()
	{
		server.on(ENTRY_PATH, request -> "PUT".equals(request.method()) ? Reply.status(204) : Reply.json(200, ENTRY));

		CoreItem item = CoreItem.of(FORM).setId("000000000000001").set("Notes", "checked");
		connector.update(item);

		TestServer.Request put = server.requests(ENTRY_PATH).get(0);
		assertEquals("PUT", put.method());
		assertEquals("{\"values\":{\"Notes\":\"checked\"}}", put.bodyText());
		assertEquals("user", item.getCreatedBy());

		connector.update(item);
		assertEquals(2, server.requests(ENTRY_PATH).size(), "an unchanged item is not written");
	}

	@Test
	void attachmentsGoToFreeFieldsInAMultipartWrite() throws Exception
	{
		server.on(ENTRY_PATH, request -> "PUT".equals(request.method()) ? Reply.status(204) : Reply.json(200, ENTRY));

		CoreItem item = CoreItem.of(FORM).setId("000000000000001");
		item.addAttachment("a.txt", AttachmentContent.ofBytes("hello".getBytes(StandardCharsets.UTF_8), "text/plain"));
		connector.update(item);

		TestServer.Request put = server.requests(ENTRY_PATH).get(1);
		assertEquals("PUT", put.method());
		assertTrue(put.header("Content-Type").startsWith("multipart/form-data; boundary="));
		String body = put.bodyText();
		assertTrue(body.contains("name=\"entry\""));
		assertTrue(body.contains("{\"values\":{\"Attachment 2\":\"a.txt\"}}"), "Attachment 1 is occupied");
		assertTrue(body.contains("name=\"attach-Attachment 2\"; filename=\"a.txt\""));
		assertTrue(body.contains("hello"));
	}

	@Test
	void attachmentNamedAfterAFieldKeepsTheField() throws Exception
	{
		server.on(ENTRY_PATH, request -> "PUT".equals(request.method()) ? Reply.status(204) : Reply.json(200, ENTRY));

		CoreItem item = CoreItem.of(FORM).setId("000000000000001");
		item.setAttachment(new AttachmentAttribute("536870914", null, null, "b.txt", "text/plain", 3, null, null,
				AttachmentContent.ofBytes("abc".getBytes(StandardCharsets.UTF_8), "text/plain")));
		connector.update(item);

		String body = "";
		for (TestServer.Request request : server.requests(ENTRY_PATH))
		{
			if ("PUT".equals(request.method())) body = request.bodyText();
		}
		assertTrue(body.contains("{\"values\":{\"Attachment 1\":\"b.txt\"}}"), "the field given by its id, even if occupied: " + body);
	}

	@Test
	void readWithAttachmentsDownloadsLazily() throws Exception
	{
		server.on(ENTRY_PATH, request -> Reply.json(200, ENTRY));
		server.on(ENTRY_PATH + "/attach/Attachment 1", request -> new Reply(200, Map.of("Content-Type", "text/plain"),
				"hello".getBytes(StandardCharsets.UTF_8), 0));

		CoreItem item = connector.read(ItemQuery.of(FORM).withAttachments(), "000000000000001");

		AttachmentAttribute attachment = item.getAttachments().iterator().next();
		assertEquals("Attachment 1", attachment.getName());
		assertEquals("log.txt", attachment.getFileName());
		assertEquals(5, attachment.getContentSize());
		assertTrue(server.requests(ENTRY_PATH + "/attach/Attachment 1").isEmpty());
		try (InputStream in = attachment.getContent().openStream())
		{
			assertEquals("hello", new String(in.readAllBytes(), StandardCharsets.UTF_8));
		}

		item.removeAttachment(attachment);
		server.on(ENTRY_PATH, request -> "PUT".equals(request.method()) ? Reply.status(204) : Reply.json(200, ENTRY));
		connector.update(item);
		assertEquals("{\"values\":{\"Attachment 1\":null}}", server.requests(ENTRY_PATH).get(1).bodyText());
	}

	@Test
	void errorsAreMapped()
	{
		server.on("/api/arsys/v1.0/fields/SME:Missing", request -> error(404, 303, "Form does not exist on server"));
		assertThrows(ItemTypeNotFoundException.class, () -> connector.describe("SME:Missing"));

		server.on(FORM_PATH, request -> error(400, 307, "Required field (without a default) not specified"));
		ValidationException mandatory = assertThrows(ValidationException.class, () -> connector.create(CoreItem.of(FORM).set("Notes", "x")));
		assertEquals(FieldError.Reason.MANDATORY, mandatory.getFieldErrors().get(0).reason());
		assertEquals("307", mandatory.getNativeCode());

		server.on(FORM_PATH, request -> error(400, 382, "The value(s) for this entry violate a unique index"));
		assertThrows(ConflictException.class, () -> connector.create(CoreItem.of(FORM).set("Notes", "x")));

		server.on(FORM_PATH, request -> error(400, 10001, "Status cannot go back"));
		ValidationException policy = assertThrows(ValidationException.class, () -> connector.create(CoreItem.of(FORM).set("Notes", "x")));
		assertEquals(FieldError.Reason.POLICY, policy.getFieldErrors().get(0).reason());

		server.on(FORM_PATH + "/000000000000009", request -> error(404, 302, "Entry does not exist in database"));
		assertThrows(ItemNotFoundException.class, () -> connector.delete(FORM, "000000000000009"));

		server.on(FORM_PATH, request -> Reply.json(404, "[{\"messageType\":\"ERROR\",\"messageNumber\":8790,\"messageText\":\"Unknown system error\","
				+ "\"appendedText\":\"HTTP 404 Not Found\"}]"));
		assertTrue(assertThrows(RuntimeException.class, () -> connector.create(CoreItem.of(FORM).set("Notes", "y"))).getMessage()
				.contains("ARERR 8790 Unknown system error: HTTP 404 Not Found"), "appendedText, as a Helix server sends it");

		server.on(FORM_PATH, request -> error(500, 8790, "Unknown system error"));
		RuntimeException server = assertThrows(RuntimeException.class, () -> connector.create(CoreItem.of(FORM).set("Notes", "x")));
		assertTrue(server.getMessage().contains("ARERR 8790 Unknown system error: detail"), "number and appended text in the message: " + server.getMessage());
	}

	@Test
	void updateIfChecksTheConditionFirst()
	{
		server.on(FORM_PATH, request -> Reply.json(200, "{\"entries\":[]}"));

		assertNull(connector.updateIf(CoreItem.of(FORM).setId("000000000000001").set("Status", "Closed"), Criteria.eq("Status", "New")));
		assertEquals("('Request ID' = \"000000000000001\") AND ('Status' = \"New\")", query(server.requests(FORM_PATH).get(0)).get("q"));
		assertTrue(server.requests(ENTRY_PATH).isEmpty());
	}

	@Test
	void closeLogsOutAndServiceLoaderFindsTheAdapter()
	{
		server.on(ENTRY_PATH, request -> Reply.json(200, ENTRY));
		connector.read(FORM, "000000000000001");
		connector.close();

		assertEquals("AR-JWT token-1", server.requests("/api/jwt/logout").get(0).header("Authorization"));
		assertThrows(IllegalStateException.class, () -> connector.read(FORM, "000000000000001"));

		try (Connector found = SMEasy.connect(config().build()))
		{
			assertEquals("helix", found.type());
		}
	}
}
