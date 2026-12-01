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

import org.smeasy.core.api.Connector;
import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.query.Criteria;

/**
 * Implements {@link Connector#updateIf}, e.g. through a server-side endpoint (atomic) or
 * update followed by verification (non-atomic).
 */
@FunctionalInterface
public interface ConditionalUpdateStrategy
{
	/**
	 * Update an item only if the stored item still matches a condition.
	 *
	 * @param item      existing item
	 * @param condition condition the stored item must match
	 * @return the updated item, <code>null</code> if the condition no longer holds
	 */
	CoreItem updateIf(CoreItem item, Criteria condition);
}
