package org.smeasy.core.spi;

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

import org.smeasy.core.api.query.Criteria;
import org.smeasy.core.api.query.ItemQuery;

import java.util.List;

/**
 * Translates portable criteria and sorting into the native query language of a platform.
 */
@FunctionalInterface
public interface QueryTranslator
{
	/**
	 * Translate criteria and sorting.
	 *
	 * @param criteria criteria, <code>null</code> to select all items
	 * @param sorts    sort criteria; the translator adds the final tie-breaker on the identifier
	 * @return native query
	 */
	String translate(Criteria criteria, List<ItemQuery.Sort> sorts);
}
