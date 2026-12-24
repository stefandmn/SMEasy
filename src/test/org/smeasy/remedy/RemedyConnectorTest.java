package org.smeasy.remedy;

/*
 * Copyright (c) 2026-2027 SMEasy Runtime
 *
 * This library, SMEasy Runtime and API for ServiceNow and BMC Helix,
 * is free software ("Licensed Software"); you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software Foundation;
 * either version 3 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * including but not limited to, the implied warranty of MERCHANTABILITY, NONINFRINGEMENT,
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

import com.bmc.arsys.api.ARException;
import com.bmc.arsys.api.AttachmentField;
import com.bmc.arsys.api.AttachmentValue;
import com.bmc.arsys.api.CharacterField;
import com.bmc.arsys.api.CharacterFieldLimit;
import com.bmc.arsys.api.Constants;
import com.bmc.arsys.api.CurrencyField;
import com.bmc.arsys.api.CurrencyValue;
import com.bmc.arsys.api.DateInfo;
import com.bmc.arsys.api.DateOnlyField;
import com.bmc.arsys.api.DateTimeField;
import com.bmc.arsys.api.DiaryField;
import com.bmc.arsys.api.DiaryItem;
import com.bmc.arsys.api.DiaryListValue;
import com.bmc.arsys.api.EnumItem;
import com.bmc.arsys.api.Entry;
import com.bmc.arsys.api.Field;
import com.bmc.arsys.api.IntegerField;
import com.bmc.arsys.api.OutputInteger;
import com.bmc.arsys.api.SelectionField;
import com.bmc.arsys.api.SelectionFieldLimit;
import com.bmc.arsys.api.SortInfo;
import com.bmc.arsys.api.StatusInfo;
import com.bmc.arsys.api.Timestamp;
import com.bmc.arsys.api.Value;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.smeasy.core.api.Connector;
import org.smeasy.core.api.SMEasy;
import org.smeasy.core.api.config.AuthConfig;
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.config.RetryPolicy;
import org.smeasy.core.api.exception.AuthenticationException;
import org.smeasy.core.api.exception.ConflictException;
import org.smeasy.core.api.exception.ConnectivityException;
import org.smeasy.core.api.exception.ConnectorConfigException;
import org.smeasy.core.api.exception.FieldError;
import org.smeasy.core.api.exception.ItemTypeNotFoundException;
import org.smeasy.core.api.exception.NotSupportedException;
import org.smeasy.core.api.exception.ValidationException;
import org.smeasy.core.api.model.AttachmentAttribute;
import org.smeasy.core.api.model.AttachmentContent;
import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.model.Currency;
import org.smeasy.core.api.query.Criteria;
import org.smeasy.core.api.query.ItemPage;
import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.core.api.query.SysAttr;
import org.smeasy.core.api.schema.AttributeDefinition;
import org.smeasy.core.api.schema.AttributeType;
import org.smeasy.core.api.schema.ItemType;
import org.smeasy.remedy.impl.RemedySession;

import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Remedy adapter over an in-memory session: conversions between AR values and items, qualifications, sorts,
 * paging, attachments and error mapping. The AR value classes are the real ones of the AR Java API; the server
 * behaviour (qualification parsing, error numbers) follows the AR documentation, not yet a server.
 */
class RemedyConnectorTest
{
	private static final String FORM = "SME:Test Form";
	private static final int STATUS = 7;
	private static final int SHORT_DESCRIPTION = 8;
	private static final int NOTES = 536870913;
	private static final int ATTACHMENT_1 = 536870914;
	private static final int ATTACHMENT_2 = 536870915;
	private static final int DUE = 536870916;
	private static final int WORK_LOG = 536870917;
	private static final int PRIORITY = 536870918;
	private static final int COST = 536870919;
	private static final int START = 536870920;

	private FakeSession session;
	private RemedyConnector remedy;

	@BeforeEach
	void setUp()
	{
		session = new FakeSession();
		remedy = RemedyConnector.create(config(RetryPolicy.disabled()), session);
	}

	private static ConnectorConfig config(RetryPolicy retry)
	{
		return ConnectorConfig.builder().name("itsm").type("remedy").url("arsys://ar.example.org:46262")
				.auth(AuthConfig.basic("user", "pw")).retry(retry).extra("keys.display." + FORM, "Short Description").build();
	}

	private static Field field(Field field, int id, String name, int option)
	{
		field.setFieldID(id);
		field.setName(name);
		field.setForm(FORM);
		field.setFieldOption(option);
		return field;
	}

	private static List<Field> formFields()
	{
		Field shortDescription = field(new CharacterField(), SHORT_DESCRIPTION, "Short Description", Constants.AR_FIELD_OPTION_REQUIRED);
		shortDescription.setFieldLimit(new CharacterFieldLimit(254, 0, 0, null, null, 0));
		Field status = field(new SelectionField(), STATUS, "Status", Constants.AR_FIELD_OPTION_REQUIRED);
		status.setFieldLimit(new SelectionFieldLimit(Arrays.asList(new EnumItem("New", 0), new EnumItem("Closed", 5))));

		return Arrays.asList(
				field(new CharacterField(), 1, "Request ID", Constants.AR_FIELD_OPTION_SYSTEM),
				field(new CharacterField(), 2, "Submitter", Constants.AR_FIELD_OPTION_REQUIRED),
				field(new DateTimeField(), 3, "Create Date", Constants.AR_FIELD_OPTION_SYSTEM),
				field(new CharacterField(), 5, "Last Modified By", Constants.AR_FIELD_OPTION_SYSTEM),
				field(new DateTimeField(), 6, "Modified Date", Constants.AR_FIELD_OPTION_SYSTEM),
				status, shortDescription,
				field(new CharacterField(), NOTES, "Notes", Constants.AR_FIELD_OPTION_OPTIONAL),
				field(new AttachmentField(), ATTACHMENT_2, "Attachment 2", Constants.AR_FIELD_OPTION_OPTIONAL),
				field(new AttachmentField(), ATTACHMENT_1, "Attachment 1", Constants.AR_FIELD_OPTION_OPTIONAL),
				field(new DateTimeField(), DUE, "Due", Constants.AR_FIELD_OPTION_OPTIONAL),
				field(new DiaryField(), WORK_LOG, "Work Log", Constants.AR_FIELD_OPTION_OPTIONAL),
				field(new IntegerField(), PRIORITY, "Priority", Constants.AR_FIELD_OPTION_OPTIONAL),
				field(new CurrencyField(), COST, "Cost", Constants.AR_FIELD_OPTION_OPTIONAL),
				field(new DateOnlyField(), START, "Start", Constants.AR_FIELD_OPTION_OPTIONAL));
	}

	private static ARException error(long number, String text)
	{
		return new ARException(List.of(new StatusInfo(Constants.AR_RETURN_ERROR, number, text, "appended")));
	}

	private String store(String shortDescription, String status)
	{
		Entry entry = new Entry();
		entry.put(SHORT_DESCRIPTION, new Value(shortDescription));
		entry.put(STATUS, new Value(status.equals("Closed") ? 5 : 0, com.bmc.arsys.api.DataType.ENUM));
		try
		{
			return session.create(FORM, entry);
		}
		catch (ARException e)
		{
			throw new AssertionError(e);
		}
	}

	@Test
	void describeMapsFieldsToAttributes()
	{
		ItemType type = remedy.describe(FORM);

		assertEquals(FORM, type.name());
		AttributeDefinition status = type.attribute("Status");
		assertEquals(AttributeType.TEXT, status.type());
		assertEquals("ENUM", status.nativeType());
		assertTrue(status.mandatory());
		assertEquals(List.of("New", "Closed"), status.options().options().stream().map(AttributeDefinition.EnumOption::label).collect(java.util.stream.Collectors.toList()));
		assertEquals(5, status.options().options().get(1).order());
		assertEquals(Integer.valueOf(254), type.attribute("Short Description").size());
		assertTrue(type.attribute("Request ID").readOnly());
		assertEquals(AttributeType.ATTACHMENT, type.attribute("Attachment 1").type());
		assertEquals(AttributeType.JOURNAL, type.attribute("Work Log").type());
		assertEquals(AttributeType.DATE, type.attribute("Start").type());

		remedy.describe(FORM);
		assertEquals(1, session.fieldCalls, "metadata is cached");

		CoreItem item = remedy.newItem(FORM);
		assertNotNull(item.getAttribute("Notes"));
		assertNull(item.getAttribute("Request ID"));
		assertNull(item.getAttribute("Attachment 1"));
	}

	@Test
	void createConvertsValuesAndReadsTheEntryBack()
	{
		Instant due = Instant.parse("2026-12-24T18:00:00Z");
		CoreItem item = remedy.newItem(FORM).set("Short Description", "Printer broken").set("Status", "Closed")
				.set("Due", due).set("Priority", 2).set("Cost", new Currency(new BigDecimal("12.50"), "EUR"))
				.set("Start", LocalDate.of(2026, 11, 30));

		CoreItem created = remedy.create(item);

		Entry written = session.lastWrite;
		assertEquals(5, written.get(STATUS).getValue());
		assertEquals(due.getEpochSecond(), ((Timestamp) written.get(DUE).getValue()).getValue());
		assertEquals(new DateInfo(2026, 11, 30).getValue(), ((DateInfo) written.get(START).getValue()).getValue());
		assertFalse(written.containsKey(1), "system fields are not written");

		assertSame(item, created);
		assertTrue(created.exists());
		assertEquals("000000000000001", created.getId());
		assertEquals("Printer broken", created.getDisplayKey());
		assertEquals("smeasy", created.getCreatedBy());
		assertNotNull(created.getCreatedOn());
		assertNull(created.getVersion());
		assertEquals("Closed", created.get("Status"));
		assertEquals(due, created.getInstant("Due"));
		assertEquals(LocalDate.of(2026, 11, 30), created.getDate("Start"));
		assertEquals(Long.valueOf(2), created.getLong("Priority"));
		assertEquals(new Currency(new BigDecimal("12.50"), "EUR"), created.getCurrency("Cost"));
		assertFalse(created.getAttribute("Status").isModified());
	}

	@Test
	void createChecksMandatoryAttributesAndUnknownSelections()
	{
		ValidationException missing = assertThrows(ValidationException.class, () -> remedy.create(remedy.newItem(FORM).set("Notes", "x")));
		assertEquals(FieldError.Reason.MANDATORY, missing.getFieldErrors().get(0).reason());
		assertEquals(0, session.creates);

		assertThrows(org.smeasy.core.api.exception.ConversionException.class,
				() -> remedy.create(remedy.newItem(FORM).set("Short Description", "x").set("Status", "Unknown")));
	}

	@Test
	void readReturnsNullForAMissingEntryAndSelectsFields()
	{
		assertNull(remedy.read(FORM, "000000000000099"));

		String id = store("Disk full", "New");
		CoreItem item = remedy.read(ItemQuery.of(FORM).select("Status"), id);

		assertEquals("New", item.get("Status"));
		assertEquals("Disk full", item.getDisplayKey(), "the display key field is always requested");
		assertEquals(List.of(1, 2, 3, 5, 6, SHORT_DESCRIPTION, STATUS), toList(session.lastFieldIds));
		assertNull(item.getAttribute("Notes"));
	}

	@Test
	void searchTranslatesCriteriaSortsAndPaging()
	{
		for (int i = 0; i < 3; i++) store("item " + i, i == 1 ? "Closed" : "New");

		ItemPage<CoreItem> page = remedy.search(ItemQuery.of(FORM)
				.where(Criteria.and(Criteria.eq("Status", "New"), Criteria.like("Short Description", "it\"em"),
						Criteria.gt(SysAttr.CREATED_ON.attribute(), Instant.ofEpochSecond(1000)), Criteria.isEmpty("Notes")))
				.orderByDesc("Short Description").offset(1).limit(2).withTotal());

		assertEquals("('Status' = \"New\") AND ('Short Description' LIKE \"%it\"\"em%\") AND ('3' > 1000) AND ('Notes' = $NULL$)",
				session.lastQualification);
		assertEquals(2, session.lastSorts.size());
		assertEquals(SHORT_DESCRIPTION, session.lastSorts.get(0).getFieldID());
		assertEquals(Constants.AR_SORT_DESCENDING, session.lastSorts.get(0).getSortOrder());
		assertEquals(1, session.lastSorts.get(1).getFieldID(), "sorts end with the entry id");
		assertEquals(1, session.lastOffset);
		assertEquals(2, session.lastLimit);
		assertEquals(Long.valueOf(3), page.total());
		assertEquals(2, page.items().size());
		assertEquals("item 1", page.items().get(0).get("Short Description"));

		assertThrows(NotSupportedException.class, () -> remedy.search(ItemQuery.of(FORM).orderBy("No Such Field")));
		assertThrows(IllegalArgumentException.class, () -> remedy.search(ItemQuery.of(FORM).limit(5000)));
	}

	@Test
	void countAndStreamUseTheServerMatches()
	{
		for (int i = 0; i < 5; i++) store("item " + i, "New");

		assertEquals(5, remedy.count(ItemQuery.of(FORM)));
		assertEquals(1, session.lastLimit);
		assertEquals(List.of(1), toList(session.lastFieldIds));

		RemedyConnector small = RemedyConnector.create(ConnectorConfig.builder().name("itsm").type("remedy").url("arsys://ar.example.org")
				.auth(AuthConfig.basic("user", "pw")).pageSize(2).build(), session);
		assertEquals(5, small.stream(ItemQuery.of(FORM)).count());
	}

	@Test
	void updateWritesModifiedValuesOnly()
	{
		String id = store("Disk full", "New");
		CoreItem item = remedy.read(FORM, id);
		item.set("Status", "Closed");

		remedy.update(item);

		assertEquals(List.of(STATUS), new ArrayList<>(session.lastWrite.keySet()));
		assertEquals("Closed", item.get("Status"));
		assertEquals(1, session.sets);

		remedy.update(item);
		assertEquals(1, session.sets, "nothing modified, nothing written");
	}

	@Test
	void fieldIdsAreAcceptedForNames()
	{
		String id = store("Disk full", "New");
		CoreItem item = remedy.read(FORM, id);
		item.set(String.valueOf(STATUS), "Closed");

		remedy.update(item);
		assertEquals(List.of(STATUS), new ArrayList<>(session.lastWrite.keySet()), "written by the field id");

		assertEquals(1, remedy.count(ItemQuery.of(FORM).where(Criteria.eq(String.valueOf(SHORT_DESCRIPTION), "Disk full"))), "criteria by the field id");
		assertThrows(RuntimeException.class, () -> remedy.update(CoreItem.of(FORM).setId(id).set("999999999", "x")), "an id the form does not have");
	}

	@Test
	void attachmentNamedAfterAFieldKeepsTheField()
	{
		CoreItem item = remedy.newItem(FORM).set("Short Description", "copy").set("Status", "New");
		item.setAttachment(new AttachmentAttribute("Attachment 2", null, null, "b.txt", "text/plain", 3, null, null,
				AttachmentContent.ofBytes("abc".getBytes(StandardCharsets.UTF_8), "text/plain")));
		remedy.create(item);

		assertNull(session.lastWrite.get(ATTACHMENT_1), "the first field stays empty");
		assertEquals("b.txt", ((AttachmentValue) session.lastWrite.get(ATTACHMENT_2).getValue()).getName(), "same field as in the source");
	}

	@Test
	void attachmentsGoToFreeAttachmentFields()
	{
		CoreItem item = remedy.newItem(FORM).set("Short Description", "with files").set("Status", "New");
		item.addAttachment("a.txt", AttachmentContent.ofBytes("hello".getBytes(StandardCharsets.UTF_8), "text/plain"));
		remedy.create(item);

		AttachmentValue first = (AttachmentValue) session.lastWrite.get(ATTACHMENT_1).getValue();
		assertEquals("a.txt", first.getName());
		assertEquals("hello", new String(first.getContent(), StandardCharsets.UTF_8));

		CoreItem read = remedy.read(ItemQuery.of(FORM).withAttachments(), item.getId());
		AttachmentAttribute attachment = read.getAttachments().iterator().next();
		assertEquals("Attachment 1", attachment.getName());
		assertEquals("a.txt", attachment.getFileName());
		assertEquals(0, session.blobs, "content is read lazily");
		assertEquals("hello", text(attachment.getContent()));
		assertEquals(1, session.blobs);

		read.addAttachment("b.txt", AttachmentContent.ofBytes("world".getBytes(StandardCharsets.UTF_8), "text/plain"));
		remedy.update(read);
		assertEquals("b.txt", ((AttachmentValue) session.lastWrite.get(ATTACHMENT_2).getValue()).getName());

		read.removeAttachment(read.getAttachments().stream().filter(a -> a.getFileName().equals("a.txt")).findFirst().get());
		remedy.update(read);
		assertNull(session.lastWrite.get(ATTACHMENT_1).getValue(), "a removed attachment is written as NULL");
		assertEquals(1, read.getAttachments().size());

		read.addAttachment("c.txt", AttachmentContent.ofBytes(new byte[1], "text/plain"));
		read.addAttachment("d.txt", AttachmentContent.ofBytes(new byte[1], "text/plain"));
		assertThrows(ValidationException.class, () -> remedy.update(read));
	}

	@Test
	void diaryIsReadAsJsonText()
	{
		String id = store("diary", "New");
		DiaryListValue diary = new DiaryListValue();
		diary.add(new DiaryItem("Demo", "first note", new Timestamp(1764497700L)));
		session.entries.get(id).put(WORK_LOG, new Value(diary));

		CoreItem item = remedy.read(FORM, id);
		assertEquals("[{\"timestamp\":\"2025-11-30T10:15:00Z\",\"user\":\"Demo\",\"text\":\"first note\"}]", item.get("Work Log"));
	}

	@Test
	void mergeCreatesOrUpdates()
	{
		CoreItem created = remedy.merge(remedy.newItem(FORM).set("Short Description", "key-1").set("Status", "New").set("Notes", "a"), "Short Description");
		assertEquals(1, session.creates);
		assertEquals(1, session.merges, "one call, the server decides");
		assertTrue(created.exists());
		assertEquals("'Short Description' = \"key-1\"", session.lastQualification);

		session.matches.put("'Short Description' = \"key-1\"", List.of(created.getId()));
		CoreItem updated = remedy.merge(CoreItem.of(FORM).set("Short Description", "key-1").set("Notes", "b"), "Short Description");
		assertEquals(created.getId(), updated.getId());
		assertEquals("b", updated.get("Notes"));
		assertEquals(1, session.creates);
		assertEquals(1, session.sets);
		assertEquals(2, session.merges);
		assertNull(session.lastSorts, "no search before the merge");
		assertEquals("b", session.entries.get(created.getId()).get(NOTES).getValue());
		assertEquals(4, session.lastMergeType, "AR_MERGE_ENTRY_DUP_MERGE by default");

		assertEquals(0, session.lastMultimatch, "several matches: nothing changed by default");
		remedy.mergeWith(CoreItem.of(FORM).set("Short Description", "key-1").set("Notes", "c"), Map.of("type", "dupoverwrite", "options", "noworkflow", "multimatch", "first"),
				"Short Description");
		assertEquals(3 | 4096, session.lastMergeType, "type and options of the call");
		assertEquals(1, session.lastMultimatch);
		assertThrows(IllegalArgumentException.class, () -> remedy.mergeWith(CoreItem.of(FORM).set("Short Description", "key-1"), Map.of("type", "dupfast"), "Short Description"));
		assertThrows(IllegalArgumentException.class, () -> remedy.mergeWith(CoreItem.of(FORM).set("Short Description", "key-1"), Map.of("multimatch", "some"), "Short Description"));
		assertThrows(IllegalArgumentException.class, () -> remedy.mergeWith(CoreItem.of(FORM).set("Short Description", "key-1"), Map.of("speed", "fast"), "Short Description"));

		assertEquals(4 | 1024 | 4096, org.smeasy.remedy.impl.RemedySettings.mergeType("dupmerge", "norequired, noworkflow"));
		assertEquals(3, org.smeasy.remedy.impl.RemedySettings.mergeType("dupoverwrite", null));
		assertThrows(IllegalArgumentException.class, () -> org.smeasy.remedy.impl.RemedySettings.mergeType("dupmerge", "fast"));
	}

	@Test
	void mergeOnTheRequestIdKeepsTheId()
	{
		CoreItem copy = CoreItem.of(FORM).setId("INC000000000042").set("Short Description", "copied").set("Status", "New");
		copy.setAttachment(new AttachmentAttribute("Attachment 2", null, null, "c.txt", "text/plain", 1, null, null,
				AttachmentContent.ofBytes("c".getBytes(StandardCharsets.UTF_8), "text/plain")));
		int searches = session.lastLimit;
		remedy.merge(copy, "$id");

		assertNull(session.lastQualification, "classic merge, no qualification");
		assertEquals("INC000000000042", session.lastMergeEntry.get(1).getValue(), "Request ID written");
		assertNotNull(session.lastMergeEntry.get(ATTACHMENT_2), "attachment in the same call");
		assertTrue(session.entries.containsKey("INC000000000042"));
		assertEquals("INC000000000042", copy.getId());
		assertEquals(searches, session.lastLimit, "no search");

		remedy.merge(CoreItem.of(FORM).setId("INC000000000042").set("Notes", "again"), "1");
		assertEquals("again", session.entries.get("INC000000000042").get(NOTES).getValue());

		CoreItem unnamed = CoreItem.of(FORM).setId("INC000000000043");
		unnamed.addAttachment("x.txt", AttachmentContent.ofBytes("x".getBytes(StandardCharsets.UTF_8), "text/plain"));
		assertThrows(IllegalArgumentException.class, () -> remedy.merge(unnamed, "$id"), "the free field is unknown before the merge");
		assertThrows(IllegalArgumentException.class, () -> remedy.merge(CoreItem.of(FORM).set("Notes", "x"), "$id"), "no id");
	}

	@Test
	void mergeOfACopyKeepsTheSystemValues()
	{
		java.time.Instant created = java.time.Instant.parse("2020-01-02T03:04:05Z");
		java.time.Instant modified = java.time.Instant.parse("2021-06-07T08:09:10Z");
		CoreItem copy = CoreItem.of(FORM).set("Short Description", "copied-1");
		copy.setSystemFields(null, created, "alice", modified, "bob", null, null);
		copy.setId("INC000000000077");
		remedy.merge(copy, "$id");

		Entry entry = session.lastMergeEntry;
		assertEquals("alice", entry.get(2).getValue(), "Submitter");
		assertEquals(created.getEpochSecond(), ((com.bmc.arsys.api.Timestamp) entry.get(3).getValue()).getValue(), "Create Date");
		assertEquals("bob", entry.get(5).getValue(), "Last Modified By");
		assertEquals(modified.getEpochSecond(), ((com.bmc.arsys.api.Timestamp) entry.get(6).getValue()).getValue(), "Modified Date");

		CoreItem read = remedy.read(FORM, "INC000000000077");
		read.set("Notes", "changed");
		remedy.merge(read, "$id");
		assertNull(session.lastMergeEntry.get(6), "an item read from the server does not write its system values");
	}

	@Test
	void updateIfChecksTheConditionAndTheWrittenValues()
	{
		String id = store("claim", "New");
		String precheck = "('1' = \"" + id + "\") AND ('Status' = \"New\")";

		session.matches.put(precheck, List.of());
		CoreItem item = remedy.read(FORM, id).set("Status", "Closed");
		assertNull(remedy.updateIf(item, Criteria.eq("Status", "New")));
		assertEquals(0, session.sets);

		session.matches.put(precheck, List.of(id));
		assertEquals("Closed", remedy.updateIf(item, Criteria.eq("Status", "New")).get("Status"));

		session.overwrite = entry -> entry.put(STATUS, new Value(0, com.bmc.arsys.api.DataType.ENUM));
		CoreItem again = remedy.read(FORM, id).set("Status", "Closed");
		assertThrows(ConflictException.class, () -> remedy.updateIf(again, Criteria.eq("Status", "New")));
	}

	@Test
	void errorsAreMappedFromTheMessageNumber()
	{
		remedy.describe(FORM);
		session.failures.add(error(303, "Form does not exist on server"));
		ItemTypeNotFoundException form = assertThrows(ItemTypeNotFoundException.class, () -> remedy.describe("Nope"));
		assertEquals("303", form.getNativeCode());
		assertEquals("appended", form.getNativeDetail());
		assertEquals("remedy", form.getConnectorType());

		session.failures.add(error(326, "Required field cannot be blank"));
		ValidationException mandatory = assertThrows(ValidationException.class, () -> remedy.create(CoreItem.of(FORM).set("Notes", "x")));
		assertEquals(FieldError.Reason.MANDATORY, mandatory.getFieldErrors().get(0).reason());

		session.failures.add(error(382, "duplicate"));
		assertThrows(ConflictException.class, () -> remedy.create(CoreItem.of(FORM).set("Notes", "x")));

		session.failures.add(error(623, "Authentication failed"));
		assertThrows(AuthenticationException.class, () -> remedy.count(ItemQuery.of(FORM)));

		session.failures.add(error(10001, "Rejected by filter"));
		ValidationException policy = assertThrows(ValidationException.class, () -> remedy.create(CoreItem.of(FORM).set("Notes", "x")));
		assertEquals(FieldError.Reason.POLICY, policy.getFieldErrors().get(0).reason());
	}

	@Test
	void retryableErrorsAreRetriedForSafeCallsOnly()
	{
		RemedyConnector retrying = RemedyConnector.create(config(new RetryPolicy(3, Duration.ZERO, 1.0)), session);
		retrying.describe(FORM);
		String id = store("retry", "New");

		session.failures.add(error(90, "Cannot establish a network connection"));
		session.failures.add(error(90, "Cannot establish a network connection"));
		assertEquals("retry", retrying.read(FORM, id).get("Short Description"));

		session.failures.add(error(90, "Cannot establish a network connection"));
		assertThrows(ConnectivityException.class, () -> retrying.create(CoreItem.of(FORM).set("Short Description", "x")));
		assertEquals(1, session.creates, "a create is never retried");
	}

	@Test
	void infoReadsTheServerInformationWithoutThePassword()
	{
		org.smeasy.core.api.SMEasy.ServerInfo info = remedy.info();

		assertEquals("AR System", info.product());
		assertEquals("9.1.00 201805251218", info.version());
		assertEquals("Oracle", info.database());
		assertEquals("19c", info.databaseVersion());
		assertEquals("arserver", info.details().get("server_name"));
		assertEquals("46262", info.details().get("tcd_tcp_port"));
		assertFalse(toList(session.lastFieldIds).contains(Constants.AR_SERVER_INFO_DB_PASSWORD));
		assertFalse(info.details().containsValue("never-read"));
	}

	@Test
	void packingListsAreThePackages()
	{
		List<org.smeasy.core.spi.PackageSupport.Package> packages = remedy.packages("smeasy");
		assertEquals(1, packages.size());
		assertEquals("SMEasy Changes", packages.get(0).name());
		assertEquals(2, remedy.packages(null).size());

		java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
		assertEquals(2, remedy.exportPackage("SMEasy Changes", out), "the objects, the packing list not counted");
		assertTrue(out.toString(java.nio.charset.StandardCharsets.UTF_8).contains("count=\"3\""), "the objects and the packing list itself");
		assertEquals(com.bmc.arsys.api.StructItemInfo.CONTAINER, session.exported.get(2).getType());

		assertThrows(org.smeasy.core.api.exception.SMEasyException.class, () -> remedy.exportPackage("Nope", new java.io.ByteArrayOutputStream()));
		assertEquals(com.bmc.arsys.api.StructItemInfo.ACTIVE_LINK, org.smeasy.remedy.impl.RemedySession.type(com.bmc.arsys.api.ReferenceType.ACTIVELINK));
		assertEquals(com.bmc.arsys.api.StructItemInfo.CONTAINER, org.smeasy.remedy.impl.RemedySession.type(com.bmc.arsys.api.ReferenceType.PACKINGLIST_GUIDE));
		assertEquals(-1, org.smeasy.remedy.impl.RemedySession.type(com.bmc.arsys.api.ReferenceType.GROUP_DATA), "data is not a definition");
	}

	@Test
	void configurationIsChecked()
	{
		assertThrows(ConnectorConfigException.class, () -> RemedyConnector.create(ConnectorConfig.builder().name("x").type("remedy")
				.url("https://ar.example.org").auth(AuthConfig.basic("u", "p")).build()));
		assertThrows(ConnectorConfigException.class, () -> RemedyConnector.create(ConnectorConfig.builder().name("x").type("remedy")
				.url("arsys://ar.example.org").build()));
		assertThrows(ConnectorConfigException.class, () -> RemedyConnector.create(ConnectorConfig.builder().name("x").type("helix")
				.url("arsys://ar.example.org").auth(AuthConfig.basic("u", "p")).build()));

		try (Connector connector = SMEasy.connect(ConnectorConfig.builder().name("x").type("remedy").url("arsys://ar.example.org:46262")
				.auth(AuthConfig.basic("u", "p")).build()))
		{
			assertTrue(connector instanceof RemedyConnector, "found by ServiceLoader, nothing sent before the first operation");
		}

		remedy.close();
		assertTrue(session.closed);
		assertThrows(IllegalStateException.class, () -> remedy.describe(FORM));
	}

	@Test
	void sessionPoolForConcurrentCalls() throws Exception
	{
		List<FakeSession> created = java.util.Collections.synchronizedList(new ArrayList<>());
		RemedySession.Pool pool = new RemedySession.Pool(() ->
		{
			FakeSession fake = new FakeSession();
			created.add(fake);
			return fake;
		}, 3);

		pool.serverInfo(new int[]{1});
		pool.serverInfo(new int[]{1});
		assertEquals(1, pool.size(), "one call at a time: one session");

		java.util.concurrent.ExecutorService threads = java.util.concurrent.Executors.newFixedThreadPool(8);
		List<java.util.concurrent.Future<?>> calls = new ArrayList<>();
		for (int i = 0; i < 40; i++) calls.add(threads.submit(() -> pool.fields(FORM)));
		for (java.util.concurrent.Future<?> call : calls) call.get();
		threads.shutdown();
		assertTrue(pool.size() >= 1 && pool.size() <= 3, "at most 3 sessions: " + pool.size());

		pool.close();
		for (FakeSession fake : created) assertTrue(fake.closed);
		assertThrows(IllegalStateException.class, () -> pool.fields(FORM));
		assertEquals(4, org.smeasy.remedy.impl.RemedySettings.from(ConnectorConfig.builder().name("x").type("remedy").url("arsys://ar")
				.auth(AuthConfig.basic("u", "p")).extra("sessions", "4").build()).sessions());
	}

	private static List<Integer> toList(int[] ids)
	{
		List<Integer> list = new ArrayList<>();
		for (int id : ids) list.add(id);
		return list;
	}

	private static String text(AttachmentContent content)
	{
		try (InputStream in = content.openStream())
		{
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		catch (java.io.IOException e)
		{
			throw new java.io.UncheckedIOException(e);
		}
	}

	/**
	 * In-memory AR server: one form, entries keyed by id; qualifications are not evaluated, a test gives the
	 * matching ids of a qualification in {@link #matches} (default: all entries).
	 */
	private static final class FakeSession implements RemedySession
	{
		final Map<String, Entry> entries = new LinkedHashMap<>();
		List<com.bmc.arsys.api.StructItemInfo> exported;
		final Map<String, List<String>> matches = new LinkedHashMap<>();
		final Deque<ARException> failures = new ArrayDeque<>();
		java.util.function.Consumer<Entry> overwrite;
		Entry lastWrite;
		String lastQualification;
		List<SortInfo> lastSorts;
		int[] lastFieldIds;
		int lastOffset;
		int lastLimit;
		int fieldCalls;
		int creates;
		int merges;
		int lastMergeType;
		int lastMultimatch = -1;
		Entry lastMergeEntry;
		int sets;
		int blobs;
		boolean closed;
		private int next = 1;

		private void fail() throws ARException
		{
			if (!failures.isEmpty()) throw failures.poll();
		}

		@Override
		public List<Field> fields(String form) throws ARException
		{
			fail();
			fieldCalls++;
			return formFields();
		}

		@Override
		public List<Entry> list(String form, String qualification, int offset, int limit, List<SortInfo> sorts, int[] fieldIds, OutputInteger count)
				throws ARException
		{
			fail();
			lastQualification = qualification;
			lastSorts = sorts;
			lastFieldIds = fieldIds;
			lastOffset = offset;
			lastLimit = limit;

			List<String> ids = qualification != null && matches.containsKey(qualification) ? matches.get(qualification) : new ArrayList<>(entries.keySet());
			if (count != null) count.setValue(ids.size());

			List<Entry> result = new ArrayList<>();
			for (int i = offset; i < Math.min(ids.size(), offset + limit); i++) result.add(copy(ids.get(i), fieldIds));
			return result;
		}

		@Override
		public Entry get(String form, String id, int[] fieldIds) throws ARException
		{
			fail();
			lastFieldIds = fieldIds;
			if (!entries.containsKey(id)) throw error(302, "Entry does not exist in database");
			return copy(id, fieldIds);
		}

		@Override
		public String create(String form, Entry entry) throws ARException
		{
			fail();
			creates++;
			lastWrite = entry;

			String id = String.format("%015d", next++);
			Entry stored = new Entry();
			stored.put(1, new Value(id));
			stored.put(2, new Value("smeasy"));
			stored.put(3, new Value(new Timestamp(1764497700L)));
			stored.put(5, new Value("smeasy"));
			stored.put(6, new Value(new Timestamp(1764497700L)));
			for (Map.Entry<Integer, Value> value : entry.entrySet())
			{
				if (value.getValue().getValue() != null) stored.put(value.getKey(), value.getValue());
			}
			entries.put(id, stored);
			return id;
		}

		@Override
		public String merge(String form, Entry entry, String qualification, int mergeType, int multimatch) throws ARException
		{
			fail();
			merges++;
			lastMergeType = mergeType;
			lastMultimatch = multimatch;
			lastQualification = qualification;
			lastMergeEntry = entry;
			if (qualification == null)
			{
				// classic merge on the Request ID (field 1 of the entry)
				String id = String.valueOf(entry.get(1).getValue());
				if (!entries.containsKey(id))
				{
					creates++;
					Entry stored = new Entry();
					for (Map.Entry<Integer, Value> value : entry.entrySet()) stored.put(value.getKey(), value.getValue());
					entries.put(id, stored);
				}
				else set(form, id, entry);
				return id;
			}
			List<String> ids = matches.containsKey(qualification) ? matches.get(qualification) : new ArrayList<String>();
			if (ids.size() > 1) throw error(8986, "More than one entry matches the qualification");
			if (ids.isEmpty()) return create(form, entry);

			set(form, ids.get(0), entry);
			return ids.get(0);
		}

		@Override
		public void set(String form, String id, Entry entry) throws ARException
		{
			fail();
			sets++;
			lastWrite = entry;
			Entry stored = entries.get(id);
			for (Map.Entry<Integer, Value> value : entry.entrySet())
			{
				if (value.getValue().getValue() == null) stored.remove(value.getKey());
				else stored.put(value.getKey(), value.getValue());
			}
			if (overwrite != null) overwrite.accept(stored);
		}

		@Override
		public void delete(String form, String id) throws ARException
		{
			fail();
			if (entries.remove(id) == null) throw error(302, "Entry does not exist in database");
		}

		@Override
		public byte[] blob(String form, String id, int fieldId)
		{
			blobs++;
			return ((AttachmentValue) entries.get(id).get(fieldId).getValue()).getContent();
		}

		@Override
		public List<String> packingLists()
		{
			return java.util.Arrays.asList("SMEasy Changes", "HPD Fixes");
		}

		@Override
		public List<com.bmc.arsys.api.StructItemInfo> packingList(String name) throws ARException
		{
			if (!name.equals("SMEasy Changes")) throw error(303, "Container does not exist on server");
			List<com.bmc.arsys.api.StructItemInfo> items = new ArrayList<>();
			items.add(new com.bmc.arsys.api.StructItemInfo(com.bmc.arsys.api.StructItemInfo.SCHEMA, "HPD:Help Desk"));
			items.add(new com.bmc.arsys.api.StructItemInfo(com.bmc.arsys.api.StructItemInfo.FILTER, "HPD:HD-Validate"));
			items.add(new com.bmc.arsys.api.StructItemInfo(com.bmc.arsys.api.StructItemInfo.CONTAINER, name));
			exported = items;
			return items;
		}

		@Override
		public byte[] exportDef(List<com.bmc.arsys.api.StructItemInfo> items)
		{
			return ("<?xml version=\"1.0\"?><definitions count=\"" + items.size() + "\"/>").getBytes(java.nio.charset.StandardCharsets.UTF_8);
		}

		@Override
		public Map<Integer, Value> serverInfo(int[] ids) throws ARException
		{
			fail();
			lastFieldIds = ids;
			Map<Integer, Value> info = new java.util.HashMap<>();
			info.put(Constants.AR_SERVER_INFO_VERSION, new Value("9.1.00 201805251218"));
			info.put(Constants.AR_SERVER_INFO_SERVER_NAME, new Value("arserver"));
			info.put(Constants.AR_SERVER_INFO_DB_TYPE, new Value("Oracle"));
			info.put(Constants.AR_SERVER_INFO_DB_VERSION, new Value("19c"));
			info.put(Constants.AR_SERVER_INFO_TCD_TCP_PORT, new Value(46262));
			info.put(Constants.AR_SERVER_INFO_DB_PASSWORD, new Value("never-read"));
			return info;
		}

		@Override
		public void close()
		{
			closed = true;
		}

		private Entry copy(String id, int[] fieldIds)
		{
			Entry stored = entries.get(id);
			Entry copy = new Entry();
			for (int field : fieldIds)
			{
				if (stored.containsKey(field)) copy.put(field, stored.get(field));
			}
			copy.setEntryId(id);
			return copy;
		}
	}
}
