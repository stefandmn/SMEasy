package org.smeasy.core.api.query;

/*
 * Copyright (c) 2026-2027 SMEasy Runtime
 *
 * This library, SMEasy Runtime and API for ServiceNow and BMC Helix/Remedy,
 * is free software ("Licensed Software"); you can redistribute it and/or modify it under the
 * terms of the GNU Lesser General Public License as published by the Free Software Foundation;
 * either version 2.1 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * including but not limited to, the implied warranty of MERCHANTABILITY, NONINFRINGEMENT,
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public License for more details.
 */

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * One page of search results.
 *
 * @param items items of the page
 * @param query query that produced this page (its offset and limit)
 * @param total total number of matching items, <code>null</code> if not requested
 * @param <T>   item type
 */
public record ItemPage<T>(List<T> items, ItemQuery query, Long total)
{
	/**
	 * Validates the components.
	 *
	 * @param items items of the page
	 * @param query query that produced this page
	 * @param total total number of matching items, <code>null</code> if not requested
	 */
	public ItemPage
	{
		items = Collections.unmodifiableList(new ArrayList<>(items));
		Objects.requireNonNull(query, "query");
	}

	/**
	 * Check if another page may follow. With a known total the answer is exact; otherwise a full page is taken
	 * as a sign that more items may exist.
	 *
	 * @return <code>true</code> if a next page may exist
	 */
	public boolean hasNext()
	{
		if (total != null) return query.getOffset() + items.size() < total;
		return items.size() == query.getLimit();
	}

	/**
	 * Get the query of the next page.
	 *
	 * @return next page query
	 */
	public ItemQuery next()
	{
		return query.next();
	}

	/**
	 * Check if the page has no items.
	 *
	 * @return <code>true</code> if empty
	 */
	public boolean isEmpty()
	{
		return items.isEmpty();
	}
}
