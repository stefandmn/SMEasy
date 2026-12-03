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
import org.smeasy.core.api.Connector;
import org.smeasy.core.api.exception.ConflictException;
import org.smeasy.core.api.exception.ErrorDetails;
import org.smeasy.core.api.model.Attribute;
import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.query.Criteria;
import org.smeasy.core.api.query.ItemPage;
import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.core.api.query.SysAttr;
import org.smeasy.core.spi.ConditionalUpdateStrategy;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Conditional update by <b>PATCH + re-read</b> (not atomic: the Table API has no compare-and-set).
 * <ol>
 * 	<li>pre-check: the record is searched with <code>sys_id=&lt;id&gt;</code> and the condition; no match means the
 * 	condition no longer holds and the result is empty;</li>
 * 	<li>the modified attributes are written with PATCH;</li>
 * 	<li>verification: the version (<code>sys_mod_count</code>) must have grown by exactly one and a re-read must
 * 	show the written values; otherwise a concurrent writer interfered and a {@link ConflictException} is thrown.</li>
 * </ol>
 * A race window remains between the pre-check and the PATCH: two callers may both pass the pre-check; at most one
 * of them succeeds, and both may lose (the record then keeps the values of the last writer). Callers should write
 * a unique claim token (e.g. node id) among the modified attributes and recover stale claims.
 */
public final class ServiceNowConditionalUpdate implements ConditionalUpdateStrategy
{
	private static final Logger log = LoggerFactory.getLogger(ServiceNowConditionalUpdate.class);

	private final Connector connector;

	/**
	 * Create the strategy.
	 *
	 * @param connector connector executing the search, update and read
	 */
	public ServiceNowConditionalUpdate(Connector connector)
	{
		this.connector = connector;
	}

	@Override
	public CoreItem updateIf(CoreItem item, Criteria condition)
	{
		Objects.requireNonNull(item.getId(), "item id");
		Objects.requireNonNull(condition, "condition");
		String name = item.getName();

		ItemQuery precheck = ItemQuery.of(name).where(Criteria.and(Criteria.eq(SysAttr.ID.attribute(), item.getId()), condition));
		ItemPage<CoreItem> found = connector.search(precheck.select().limit(1));
		if (found.items().isEmpty())
		{
			log.debug("[{}] updateIf {} {}: condition not met, no update", connector.name(), name, item.getId());
			return null;
		}

		Long before = found.items().get(0).getVersion();

		Map<String, String> written = new LinkedHashMap<>();
		for (Attribute attribute : item.getModifiedAttributes())
		{
			written.put(attribute.getName(), ServiceNowValues.encode(attribute.getValue()));
		}

		connector.update(item);

		if (before != null && item.getVersion() != null && item.getVersion() != before + 1)
		{
			throw conflict(name, "Record was modified concurrently during the conditional update", before + 1, item.getVersion());
		}

		CoreItem current = connector.read(ItemQuery.of(name).select(written.keySet().toArray(new String[0])), item.getId());
		if (current == null) throw conflict(name, "Record was deleted during the conditional update", before != null ? before + 1 : null, null);

		for (Map.Entry<String, String> value : written.entrySet())
		{
			String actual = current.getRaw(value.getKey());
			if (!Objects.equals(value.getValue(), actual != null ? actual : ""))
			{
				throw conflict(name, "Attribute '" + value.getKey() + "' was overwritten by a concurrent update",
						before != null ? before + 1 : null, current.getVersion());
			}
		}

		log.debug("[{}] updateIf {} {}: updated, {} attribute(s) checked", connector.name(), name, item.getId(), written.size());
		return item;
	}

	private ConflictException conflict(String name, String message, Long expected, Long actual)
	{
		log.debug("[{}] updateIf {}: conflict, {} (version expected {}, found {})", connector.name(), name, message, expected, actual);
		return new ConflictException(message, ErrorDetails.builder().connectorType(connector.type()).connectorName(connector.name())
				.operation("updateIf").itemType(name).build(), expected, actual, null);
	}
}
