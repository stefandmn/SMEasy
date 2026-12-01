package org.smeasy.core.api.model;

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

import org.junit.jupiter.api.Test;
import org.smeasy.core.api.exception.ConversionException;
import org.smeasy.core.api.model.*;
import org.smeasy.core.api.schema.AttributeDefinition.EnumMode;
import org.smeasy.core.api.schema.AttributeDefinition.EnumOption;
import org.smeasy.core.api.schema.AttributeDefinition.EnumSpec;
import org.smeasy.core.api.schema.AttributeDefinition;
import org.smeasy.core.api.schema.AttributeType;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CoreItemTest
{
	@Test
	void setMarksModifiedAndLoadDoesNot()
	{
		CoreItem item = CoreItem.of("incident");
		item.set("short_description", "Printer down");

		Attribute loaded = new Attribute("state", null);
		loaded.load("2", "In Progress");
		item.setAttribute(loaded);

		assertTrue(item.getAttribute("short_description").isModified());
		assertFalse(item.getAttribute("state").isModified());
		assertEquals(List.of(item.getAttribute("short_description")), item.getModifiedAttributes());

		item.markClean();
		assertTrue(item.getModifiedAttributes().isEmpty());
	}

	@Test
	void setterClearsDisplayValue()
	{
		Attribute state = new Attribute("state", null);
		state.load("2", "In Progress");
		state.setValue("3");

		assertNull(state.getDisplayValue());
		assertTrue(state.isModified());
	}

	@Test
	void systemFieldsAndExists()
	{
		CoreItem item = CoreItem.of("incident");
		assertFalse(item.exists());

		item.setId("abc");
		assertEquals("abc", item.getId());
		assertFalse(item.exists(), "a manual id is only a lookup key");

		Instant now = Instant.parse("2026-11-29T18:30:00Z");
		item.setSystemFields("abc", now, "admin", now, "admin", 3L, "incident");

		assertTrue(item.exists());
		assertEquals(3L, item.getVersion());
		assertNull(item.getDisplayKey(), "no keys unless set by the connector");

		item.set("number", "INC0010001").set("u_instance", "AG1");
		item.setKeys("number", java.util.Map.of("instance", "u_instance"));
		assertEquals("INC0010001", item.getDisplayKey(), "the display key is the value of its attribute");
		assertEquals("number", item.getDisplayKeyAttribute());
		assertEquals("AG1", item.getLinkedKey("instance"));
		assertEquals(java.util.Map.of("instance", "AG1"), item.getLinkedKeys());
		assertNull(item.getLinkedKey("record"));

		item.setSystemFields(null, null, null, null, null, null, null);
		assertFalse(item.exists());
		assertNull(item.getId());
	}

	@Test
	void typedGettersConvertRawValues()
	{
		CoreItem item = CoreItem.of("incident")
				.set("count", "3")
				.set("amount", "12.50")
				.set("active", "1")
				.set("opened_at", "2026-11-29 18:30:00")
				.set("iso", "2026-11-29T18:30:00Z")
				.set("epoch", 1_700_000_000L)
				.set("due", "2026-11-29")
				.set("at", "1970-01-01 14:30:00")
				.set("duration", "1970-01-03 04:05:06")
				.set("watch_list", "a, b,c")
				.set("empty", "");

		assertEquals(3L, item.getLong("count"));
		assertEquals(new BigDecimal("12.50"), item.getDecimal("amount"));
		assertEquals(Boolean.TRUE, item.getBoolean("active"));
		assertEquals(Instant.parse("2026-11-29T18:30:00Z"), item.getInstant("opened_at"));
		assertEquals(Instant.parse("2026-11-29T18:30:00Z"), item.getInstant("iso"));
		assertEquals(Instant.ofEpochSecond(1_700_000_000L), item.getInstant("epoch"));
		assertEquals(LocalDate.of(2026, 11, 29), item.getDate("due"));
		assertEquals(LocalTime.of(14, 30), item.getTime("at"));
		assertEquals(Duration.ofDays(2).plusHours(4).plusMinutes(5).plusSeconds(6), item.getDuration("duration"));
		assertEquals(List.of("a", "b", "c"), item.getList("watch_list"));
		assertNull(item.getLong("empty"));
		assertNull(item.getLong("missing"));
		assertNull(item.getList("missing"));
	}

	@Test
	void invalidValueThrowsConversionException()
	{
		CoreItem item = CoreItem.of("incident").set("count", "three");

		ConversionException e = assertThrows(ConversionException.class, () -> item.getLong("count"));
		assertEquals("count", e.getAttribute());
		assertEquals(Long.class, e.getExpectedType());
		assertEquals("three", e.getRawValue());
	}

	@Test
	void referenceIsTheIdWithDisplayValueAndTarget()
	{
		AttributeDefinition definition = new AttributeDefinition(null, "caller_id", "Caller", AttributeType.REFERENCE,
				"reference", 32, false, false, "sys_user", null);
		Attribute caller = new Attribute("caller_id", definition);
		caller.load("6816f79c", "Abel Tuter");

		CoreItem item = CoreItem.of("incident");
		item.setAttribute(caller);

		assertEquals("6816f79c", item.getRaw("caller_id"));
		assertEquals("Abel Tuter", item.getAttribute("caller_id").getDisplayValue());
		assertEquals("sys_user", item.getAttribute("caller_id").getDefinition().referenceTarget());
	}

	@Test
	void currencyValues()
	{
		CoreItem item = CoreItem.of("alm_asset").set("cost", "1799.99");
		Attribute loaded = new Attribute("price", null);
		loaded.load(new Currency(new BigDecimal("12.50"), "EUR"), "€12.50");
		item.setAttribute(loaded);

		assertEquals(new Currency(new BigDecimal("1799.99"), null), item.getCurrency("cost"));
		assertEquals(new Currency(new BigDecimal("12.50"), "EUR"), item.getCurrency("price"));
		assertEquals("12.50", item.getRaw("price"));
		assertEquals(new BigDecimal("12.50"), item.getDecimal("price"));
	}

	@Test
	void labelComesFromOptions()
	{
		EnumSpec options = new EnumSpec(EnumMode.DROPDOWN_WITHOUT_NONE,
				List.of(new EnumOption(1, "New", 1, null), new EnumOption(2, "In Progress", 2, null)));
		AttributeDefinition definition = new AttributeDefinition(null, "state", "State", AttributeType.INTEGER,
				"integer", null, false, true, null, options);
		Attribute state = new Attribute("state", definition);
		state.load("2", null);

		CoreItem item = CoreItem.of("incident");
		item.setAttribute(state);

		assertEquals("In Progress", item.getLabel("state"));
		assertTrue(state.isMandatory());
		assertEquals(AttributeType.INTEGER, state.getType());
	}

	@Test
	void lightweightAttributeHasNoMetadata()
	{
		Attribute attribute = CoreItem.of("incident").set("x", 1).getAttribute("x");

		assertNull(attribute.getDefinition());
		assertFalse(attribute.isReadOnly());
		assertEquals(AttributeType.UNKNOWN, attribute.getType());
	}

	@Test
	void attachmentsAddAndRemove()
	{
		CoreItem item = CoreItem.of("incident");
		AttachmentAttribute added = item.addAttachment("report.pdf", AttachmentContent.ofBytes("x".getBytes(StandardCharsets.UTF_8), null));

		assertTrue(added.isNew());
		assertTrue(added.isModified());
		assertEquals("attachment:new:1", added.getName());
		assertEquals("application/pdf", added.getContentType());
		assertEquals(1, added.getContentSize());

		item.removeAttachment(added);
		assertTrue(item.getAttachments().isEmpty());

		AttachmentAttribute stored = new AttachmentAttribute("attachment:abc", null, "abc", "log.txt", "text/plain",
				10, null, "admin", AttachmentContent.ofBytes(new byte[10], "text/plain"));
		item.setAttachment(stored);
		assertFalse(stored.isModified());

		item.removeAttachment(stored);
		assertTrue(stored.isRemoved());
		assertTrue(item.getAttachments().isEmpty());
		assertEquals(1, item.getAllAttachments().size());

		item.markClean();
		assertTrue(item.getAllAttachments().isEmpty());
	}

	@Test
	void removingForeignAttachmentFails()
	{
		CoreItem first = CoreItem.of("incident");
		AttachmentAttribute attachment = first.addAttachment("a.txt", AttachmentContent.ofBytes(new byte[0], null));

		assertThrows(IllegalArgumentException.class, () -> CoreItem.of("incident").removeAttachment(attachment));
	}

	@Test
	void oneShotStreamCanBeOpenedOnce() throws Exception
	{
		AttachmentContent content = AttachmentContent.ofStream(new java.io.ByteArrayInputStream(new byte[3]), 3, null);

		assertFalse(content.isRepeatable());
		content.openStream().close();
		assertThrows(java.io.IOException.class, content::openStream);
	}
}
