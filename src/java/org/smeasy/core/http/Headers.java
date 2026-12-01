package org.smeasy.core.http;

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

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Header helpers.
 */
final class Headers
{
	private Headers()
	{
	}

	/**
	 * Get the first value of a header, ignoring the case of its name.
	 *
	 * @param headers headers
	 * @param name    header name
	 * @return header value, if present
	 */
	static Optional<String> first(Map<String, List<String>> headers, String name)
	{
		return headers.entrySet().stream()
				.filter(entry -> entry.getKey().equalsIgnoreCase(name) && !entry.getValue().isEmpty())
				.map(entry -> entry.getValue().get(0))
				.findFirst();
	}
}
