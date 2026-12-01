package org.smeasy.core.api;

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

import org.smeasy.core.api.exception.AccessDeniedException;
import org.smeasy.core.api.exception.ConflictException;
import org.smeasy.core.api.exception.ItemNotFoundException;
import org.smeasy.core.api.exception.ItemTypeNotFoundException;
import org.smeasy.core.api.exception.NotSupportedException;
import org.smeasy.core.api.exception.PartialFailureException;
import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.query.Criteria;
import org.smeasy.core.api.query.ItemPage;
import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.core.api.schema.ItemType;

import java.util.stream.Stream;

/**
 * Connection to one Service Management platform instance, with all the operations on its items. A connector is
 * thread-safe, created once (by {@link SMEasy#connect} or the static <code>create</code> method of an adapter) and
 * closed when no longer needed.
 * <p>
 * Writes work on the given {@link CoreItem} instance: after a successful write the item holds the identifier,
 * the system fields and the values returned by the server, and its modified flags are cleared. The same
 * operations are available on the item itself ({@link CoreItem#create(Connector)}, ...), which delegate here.
 * <p>
 * An operation a platform cannot perform throws {@link NotSupportedException}. Whether an operation is atomic
 * depends on the platform and is documented by each adapter.
 */
public interface Connector extends AutoCloseable
{
	/**
	 * Get the connector type, which selects the adapter.
	 *
	 * @return connector type, e.g. <code>snow</code>, <code>helix</code>
	 */
	String type();

	/**
	 * Get the connector name from the configuration.
	 *
	 * @return connector name, e.g. <code>pdi</code>
	 */
	String name();

	/**
	 * Create a new item with metadata: the item type is validated, its metadata loaded (and cached) and all its
	 * attributes pre-populated, empty and unmodified.
	 *
	 * @param name item type name
	 * @return new item
	 * @throws ItemTypeNotFoundException     if the item type does not exist
	 * @throws NotSupportedException         if the item type is not supported
	 * @throws AccessDeniedException         if the metadata cannot be read
	 */
	CoreItem newItem(String name);

	/**
	 * Describe an item type. The result is cached by the connector.
	 *
	 * @param name item type name
	 * @return item type description
	 * @throws ItemTypeNotFoundException if the item type does not exist
	 */
	ItemType describe(String name);

	/**
	 * Read an item by identifier, with all its attributes (raw values).
	 *
	 * @param name item type name
	 * @param id   item identifier
	 * @return the item, <code>null</code> if it does not exist
	 */
	default CoreItem read(String name, String id)
	{
		return read(ItemQuery.of(name), id);
	}

	/**
	 * Read an item by identifier, loading what the query selects: attributes, display values, attachments
	 * ({@link ItemQuery#select}, {@link ItemQuery#withDisplayValues()}, {@link ItemQuery#withAttachments()}).
	 * Criteria, sorting and paging of the query are ignored.
	 *
	 * @param select query giving the item type name and the selection
	 * @param id     item identifier
	 * @return the item, <code>null</code> if it does not exist
	 */
	CoreItem read(ItemQuery select, String id);

	/**
	 * Search items. The query selects the attributes, display values and attachments to load; a final sort on
	 * the identifier is always added, for stable paging.
	 *
	 * @param query query, including its offset and limit
	 * @return page of results, empty if nothing matches
	 */
	ItemPage<CoreItem> search(ItemQuery query);

	/**
	 * Stream all matching items. Pages of the configured size are fetched lazily, only when consumed, without counting.
	 *
	 * @param query query; its offset and limit are ignored
	 * @return lazy stream of items; must be closed
	 */
	Stream<CoreItem> stream(ItemQuery query);

	/**
	 * Count matching items. Sorting and paging of the query are ignored.
	 *
	 * @param query query
	 * @return number of items
	 */
	long count(ItemQuery query);

	/**
	 * Create an item, then upload its new attachments. Every attribute having a value is sent, as well as the
	 * attributes explicitly set to <code>null</code>. Never retried automatically.
	 *
	 * @param item new item; receives the identifier and the values returned by the server
	 * @return the same item
	 * @throws PartialFailureException if the item was created but an attachment failed
	 */
	CoreItem create(CoreItem item);

	/**
	 * Update an item: only modified attributes are sent; added attachments are uploaded and removed ones deleted.
	 * On success the item holds the values returned by the server and its modified flags are cleared.
	 *
	 * @param item existing item, with an identifier
	 * @return the same item
	 * @throws IllegalStateException if the item has no identifier
	 * @throws ItemNotFoundException if the item no longer exists on the server
	 */
	CoreItem update(CoreItem item);

	/**
	 * Create the item if it has no identifier, else update it.
	 *
	 * @param item item
	 * @return the same item
	 */
	default CoreItem save(CoreItem item)
	{
		return item.getId() == null ? create(item) : update(item);
	}

	/**
	 * Upsert by business keys: the item is searched by the values of its key attributes, then created or updated.
	 *
	 * @param item          item
	 * @param keyAttributes names of the key attributes (at least one)
	 * @return the same item
	 * @throws ConflictException if more than one item matches the keys
	 */
	CoreItem merge(CoreItem item, String... keyAttributes);

	/**
	 * Update an item only if the stored item still matches a condition (e.g. claim of a queue record).
	 *
	 * @param item      existing item, with an identifier
	 * @param condition condition the stored item must match
	 * @return the updated item, <code>null</code> if the condition no longer holds
	 * @throws IllegalStateException if the item has no identifier
	 * @throws ConflictException     if the condition was lost during the update
	 */
	CoreItem updateIf(CoreItem item, Criteria condition);

	/**
	 * Delete an item by identifier.
	 *
	 * @param name item type name
	 * @param id   item identifier
	 * @throws ItemNotFoundException if the item does not exist
	 */
	void delete(String name, String id);

	/**
	 * Delete an item read or created before. On success the item no longer exists: its identifier and system
	 * fields are cleared, its attribute values are kept.
	 *
	 * @param item existing item
	 * @throws IllegalStateException if the item does not exist ({@link CoreItem#exists()})
	 * @throws ItemNotFoundException if the item no longer exists on the server
	 */
	default void delete(CoreItem item)
	{
		if (!item.exists()) throw new IllegalStateException("Item '" + item.getName() + "' does not exist; nothing to delete");

		delete(item.getName(), item.getId());
		item.setSystemFields(null, null, null, null, null, null, null);
	}

	/**
	 * Get information about the platform instance: product, version, build, database and the native details
	 * (ServiceNow: system properties and <code>xmlstats.do</code>; AR System: server information).
	 *
	 * @return server information
	 * @throws NotSupportedException if the adapter or the instance gives no such information
	 * @throws AccessDeniedException if the user may not read it
	 */
	default SMEasy.ServerInfo info()
	{
		throw new NotSupportedException("Connector '" + name() + "' (" + type() + ") gives no server information");
	}

	/**
	 * Release the resources of the connector.
	 */
	@Override
	void close();
}
