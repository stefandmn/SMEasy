package org.smeasy.contract;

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

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.smeasy.core.api.Connector;
import org.smeasy.core.api.SMEasy;
import org.smeasy.core.api.config.ConfigMapper;
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.exception.ItemNotFoundException;
import org.smeasy.core.api.exception.ItemTypeNotFoundException;
import org.smeasy.core.api.model.AttachmentAttribute;
import org.smeasy.core.api.model.AttachmentContent;
import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.query.Criteria;
import org.smeasy.core.api.query.ItemPage;
import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.core.api.schema.ItemType;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Contract of a {@link Connector}: one test suite executed against every adapter, on a live instance.
 * <p>
 * The suite is opt-in: it runs only when the system property <code>contract.config</code> names a private connector
 * configuration file (<code>ant contract -Dcontract.config=...</code>). The connector is created with
 * {@link SMEasy#connect(ConnectorConfig)}, with a page size of 2 so that streams cross several pages.
 * <p>
 * Every record the suite writes carries a unique marker in the text attribute and is deleted at the end:
 * <code>&lt;marker&gt;-q-*</code> is a fixed data set used by the read-only tests, <code>&lt;marker&gt;-w-*</code>
 * are records created by the write tests. An adapter subclass names the item type and its attributes.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public abstract class ConnectorContractTest
{
	/** System property naming the connector configuration file. */
	public static final String CONFIG_PROPERTY = "contract.config";

	private static final String[] KEYS = { "a", "b", "c", "d", "e" };

	private ConnectorConfig config;
	private Connector connector;
	private String marker;

	/**
	 * Get the connector type the subclass tests; the suite is skipped when the configuration has another type.
	 *
	 * @return connector type (e.g. <code>snow</code>)
	 */
	protected abstract String connectorType();

	/**
	 * Get the item type used by the suite; the platform must allow creating and deleting its records.
	 *
	 * @return item type name (e.g. <code>incident</code>)
	 */
	protected abstract String type();

	/**
	 * Get a writable free-text attribute of {@link #type()}, long enough for the markers of the suite (60 characters).
	 *
	 * @return attribute name (e.g. <code>short_description</code>)
	 */
	protected abstract String text();

	/**
	 * Get a second writable free-text attribute of {@link #type()}.
	 *
	 * @return attribute name (e.g. <code>description</code>)
	 */
	protected abstract String other();

	/**
	 * Get an identifier that is well-formed for the platform but does not exist.
	 *
	 * @return missing identifier
	 */
	protected abstract String missingId();

	/**
	 * Get a setting of the contract run (<code>contract.*</code> keys): a system property (<code>ant
	 * -Dcontract.form=...</code>, so that the connector file stays unchanged), else the connector configuration.
	 *
	 * @param key          key
	 * @param defaultValue value when the key is missing
	 * @return value
	 */
	protected String setting(String key, String defaultValue)
	{
		return System.getProperty(key, config.extra().getOrDefault(key, defaultValue));
	}

	/**
	 * Get the connector under test.
	 *
	 * @return connector
	 */
	protected Connector connector()
	{
		return connector;
	}

	@BeforeAll
	void connect()
	{
		// as the shell: without a name key the connector is named after the file
		Path path = Path.of(System.getProperty(CONFIG_PROPERTY));
		java.util.Properties properties = new java.util.Properties();
		try (java.io.Reader reader = java.nio.file.Files.newBufferedReader(path, StandardCharsets.UTF_8))
		{
			properties.load(reader);
		}
		catch (java.io.IOException e)
		{
			throw new java.io.UncheckedIOException(e);
		}
		properties.putIfAbsent("name", path.getFileName().toString().replaceFirst("\\.properties$", ""));
		ConnectorConfig file = ConfigMapper.fromProperties(properties, org.smeasy.core.spi.SecretResolver.defaults());
		Assumptions.assumeTrue(connectorType().equals(file.type()), "The contract configuration is for type '" + file.type() + "'");
		config = new ConnectorConfig(file.name(), file.type(), file.url(), file.auth(), file.timeout(),
				2, file.maxPageSize(), file.retry(), file.tls(), file.proxy(), file.extra());

		connector = SMEasy.connect(config);
		marker = "smeasy-contract-" + Long.toString(System.currentTimeMillis(), 36);

		for (int i = 0; i < KEYS.length; i++)
		{
			connector.create(CoreItem.of(type()).set(text(), marker + "-q-" + KEYS[i]).set(other(), "group-" + (i % 2)));
		}
	}

	@AfterAll
	void cleanUp()
	{
		if (connector == null) return;

		try
		{
			List<CoreItem> items = connector.stream(ItemQuery.of(type()).where(Criteria.startsWith(text(), marker)).select(text()))
					.collect(Collectors.toList());
			for (CoreItem item : items)
			{
				connector.delete(item);
			}
		}
		finally
		{
			connector.close();
		}
	}

	private ItemQuery dataSet()
	{
		return ItemQuery.of(type()).where(Criteria.startsWith(text(), marker + "-q-"));
	}

	private List<String> texts(List<CoreItem> items)
	{
		List<String> texts = new ArrayList<>();
		for (CoreItem item : items)
		{
			texts.add(item.getRaw(text()).substring(marker.length() + 3));
		}

		return texts;
	}

	private CoreItem newRecord(String suffix)
	{
		return CoreItem.of(type()).set(text(), marker + "-w-" + suffix).set(other(), "initial");
	}

	@Test
	void createSetsServerFields()
	{
		CoreItem item = connector.create(newRecord("create"));

		assertTrue(item.exists());
		assertNotNull(item.getId());
		assertNotNull(item.getCreatedOn());
		assertEquals(marker + "-w-create", item.getRaw(text()));
		assertTrue(item.getModifiedAttributes().isEmpty(), "a written item is clean");
	}

	@Test
	void readById()
	{
		CoreItem created = connector.create(newRecord("read"));
		CoreItem read = connector.read(type(), created.getId());

		assertEquals(created.getId(), read.getId());
		assertEquals(marker + "-w-read", read.getRaw(text()));
		assertEquals("initial", read.getRaw(other()));
		assertTrue(read.exists());
	}

	@Test
	void readMissingIdReturnsNull()
	{
		assertNull(connector.read(type(), missingId()));
	}

	@Test
	void readHonoursTheSelection()
	{
		CoreItem created = connector.create(newRecord("select"));
		CoreItem read = connector.read(ItemQuery.of(type()).select(text()), created.getId());

		assertEquals(marker + "-w-select", read.getRaw(text()));
		assertNull(read.getAttribute(other()), "attributes outside the selection are not loaded");
		assertNotNull(read.getCreatedOn(), "system fields are always loaded");
	}

	@Test
	void updateWritesTheModifiedAttributes()
	{
		CoreItem item = connector.create(newRecord("update"));
		Long version = item.getVersion();

		item.set(other(), "changed");
		connector.update(item);

		assertTrue(item.getModifiedAttributes().isEmpty());
		assertEquals("changed", connector.read(type(), item.getId()).getRaw(other()));
		if (version != null) assertTrue(item.getVersion() > version, "the version increases on update");
	}

	@Test
	void updateOfALookupKeyWritesOnlyTheSetAttributes()
	{
		CoreItem created = connector.create(newRecord("partial"));

		CoreItem partial = CoreItem.of(type()).setId(created.getId()).set(other(), "partial");
		connector.update(partial);

		CoreItem read = connector.read(type(), created.getId());
		assertEquals("partial", read.getRaw(other()));
		assertEquals(marker + "-w-partial", read.getRaw(text()), "attributes not set stay unchanged");
	}

	@Test
	void saveCreatesThenUpdates()
	{
		CoreItem item = newRecord("save");
		connector.save(item);
		String id = item.getId();

		item.set(other(), "saved");
		connector.save(item);

		assertEquals(id, item.getId());
		assertEquals("saved", connector.read(type(), id).getRaw(other()));
	}

	@Test
	void deleteRemovesTheRecord()
	{
		CoreItem item = connector.create(newRecord("delete"));
		String id = item.getId();

		connector.delete(item);

		assertFalse(item.exists());
		assertNull(connector.read(type(), id));
	}

	@Test
	void deleteOfAMissingRecordFails()
	{
		assertThrows(ItemNotFoundException.class, () -> connector.delete(type(), missingId()));
	}

	@Test
	void updateOfAMissingRecordFails()
	{
		CoreItem missing = CoreItem.of(type()).setId(missingId()).set(other(), "x");

		assertThrows(ItemNotFoundException.class, () -> connector.update(missing));
	}

	@Test
	void unknownItemTypeFails()
	{
		assertThrows(ItemTypeNotFoundException.class, () -> connector.describe("smeasy_no_such_type"));
	}

	@Test
	void describeAndNewItem()
	{
		ItemType itemType = connector.describe(type());
		assertNotNull(itemType.attribute(text()));
		assertNotNull(itemType.attribute(other()));

		CoreItem item = connector.newItem(type());
		assertFalse(item.exists());
		assertNotNull(item.getAttribute(text()), "attributes are pre-populated");
		assertTrue(item.getModifiedAttributes().isEmpty());
	}

	@Test
	void searchSortsAscendingAndDescending()
	{
		assertEquals(List.of("a", "b", "c", "d", "e"), texts(connector.search(dataSet().orderBy(text())).items()));
		assertEquals(List.of("e", "d", "c", "b", "a"), texts(connector.search(dataSet().orderByDesc(text())).items()));
	}

	@Test
	void searchByCriteria()
	{
		assertEquals(List.of("c"), texts(connector.search(dataSet().and(Criteria.eq(text(), marker + "-q-c"))).items()));
		assertEquals(List.of("a", "c", "e"), texts(connector.search(dataSet().and(Criteria.eq(other(), "group-0")).orderBy(text())).items()));
		assertEquals(List.of("b", "d"), texts(connector.search(dataSet().and(Criteria.in(text(), marker + "-q-b", marker + "-q-d"))
				.orderBy(text())).items()));
		assertEquals(List.of("b", "d"), texts(connector.search(dataSet().and(Criteria.neq(other(), "group-0")).orderBy(text())).items()));
		assertEquals(List.of("a", "e"), texts(connector.search(dataSet().and(Criteria.or(Criteria.like(text(), "-q-a"),
				Criteria.like(text(), "-q-e"))).orderBy(text())).items()));
		assertEquals(5, connector.search(ItemQuery.of(type()).where(Criteria.like(text(), marker + "-q-"))).items().size());
		assertTrue(connector.search(dataSet().and(Criteria.eq(other(), "no-such-value"))).isEmpty());
	}

	@Test
	void searchPagesWithTotal()
	{
		ItemPage<CoreItem> first = connector.search(dataSet().orderBy(text()).limit(2).withTotal());

		assertEquals(List.of("a", "b"), texts(first.items()));
		assertEquals(Long.valueOf(5), first.total());
		assertTrue(first.hasNext());

		Set<String> seen = new HashSet<>(texts(first.items()));
		ItemPage<CoreItem> page = first;
		while (page.hasNext())
		{
			page = connector.search(page.next());
			seen.addAll(texts(page.items()));
		}
		assertEquals(Set.of("a", "b", "c", "d", "e"), seen);
	}

	@Test
	void streamCrossesPages()
	{
		try (Stream<CoreItem> items = connector.stream(dataSet().orderByDesc(text())))
		{
			assertEquals(List.of("e", "d", "c", "b", "a"), texts(items.collect(Collectors.toList())));
		}
	}

	@Test
	void countMatchesTheSearch()
	{
		assertEquals(5, connector.count(dataSet()));
		assertEquals(2, connector.count(dataSet().and(Criteria.eq(other(), "group-1"))));
		assertEquals(0, connector.count(dataSet().and(Criteria.eq(other(), "no-such-value"))));
	}

	@Test
	void itemReadByExample()
	{
		assertEquals(1, CoreItem.of(type()).set(text(), marker + "-q-d").count(connector));

		CoreItem example = CoreItem.of(type()).set(text(), marker + "-q-d").read(connector);
		assertTrue(example.exists(), "the found item is loaded into the example");
		assertEquals("group-1", example.getRaw(other()));

		CoreItem none = CoreItem.of(type()).set(text(), marker + "-q-none").read(connector);
		assertFalse(none.exists(), "nothing found leaves the item unchanged");
	}

	@Test
	void mergeInsertsThenUpdates()
	{
		CoreItem first = connector.merge(newRecord("merge"), text());
		assertTrue(first.exists());

		CoreItem second = connector.merge(CoreItem.of(type()).set(text(), marker + "-w-merge").set(other(), "merged"), text());

		assertEquals(first.getId(), second.getId());
		assertEquals("merged", connector.read(type(), first.getId()).getRaw(other()));
	}

	@Test
	void updateIfAppliesOnlyWhenTheConditionHolds()
	{
		CoreItem created = connector.create(newRecord("claim"));

		CoreItem claim = CoreItem.of(type()).setId(created.getId()).set(other(), "claimed");
		assertNotNull(connector.updateIf(claim, Criteria.eq(other(), "initial")));
		assertEquals("claimed", connector.read(type(), created.getId()).getRaw(other()));

		CoreItem again = CoreItem.of(type()).setId(created.getId()).set(other(), "claimed-again");
		assertNull(connector.updateIf(again, Criteria.eq(other(), "initial")));
		assertEquals("claimed", connector.read(type(), created.getId()).getRaw(other()));
	}

	@Test
	void attachmentsAreWrittenReadAndRemoved() throws Exception
	{
		byte[] data = "contract attachment".getBytes(StandardCharsets.UTF_8);
		CoreItem item = newRecord("attachment");
		item.addAttachment("contract.txt", AttachmentContent.ofBytes(data, "text/plain"));
		connector.create(item);

		CoreItem read = connector.read(ItemQuery.of(type()).withAttachments(), item.getId());
		assertEquals(1, read.getAttachments().size());
		AttachmentAttribute attachment = read.getAttachments().iterator().next();
		assertEquals("contract.txt", attachment.getFileName());
		assertEquals(data.length, attachment.getContentSize());
		try (InputStream in = attachment.getContent().openStream())
		{
			assertArrayEquals(data, in.readAllBytes());
		}

		read.removeAttachment(attachment);
		connector.update(read);
		assertTrue(connector.read(ItemQuery.of(type()).withAttachments(), item.getId()).getAttachments().isEmpty());
	}
}
