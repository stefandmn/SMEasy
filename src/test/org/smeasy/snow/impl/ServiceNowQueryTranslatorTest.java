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

import org.junit.jupiter.api.Test;
import org.smeasy.core.api.exception.NotSupportedException;
import org.smeasy.core.api.exception.ValidationException;
import org.smeasy.core.api.query.Criteria;
import org.smeasy.core.api.query.ItemQuery.Sort;
import org.smeasy.core.api.query.SysAttr;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.smeasy.core.api.query.Criteria.*;

class ServiceNowQueryTranslatorTest
{
	private final ServiceNowQueryTranslator translator = new ServiceNowQueryTranslator();

	@Test
	void pseudoSqlCriteria()
	{
		Criteria criteria = Criteria.parse("'active' = true AND ('priority' = 1 OR 'priority' = 2) AND '$createdOn' > \"2026-01-01 00:00:00\"");
		assertEquals("active=true^priority=1^ORpriority=2^sys_created_on>2026-01-01 00:00:00^ORDERBYsys_id", translator.translate(criteria, java.util.Collections.emptyList()));
		assertEquals("short_descriptionLIKEprinter^priorityIN1,2", translator.criteria(Criteria.parse("short_description LIKE \"%printer%\" AND priority IN (1, 2)")));
	}

	@Test
	void conditionsAndTieBreaker()
	{
		Criteria criteria = and(eq("active", true), neq("state", 7), in("priority", 1, 2), like("short_description", "printer"),
				startsWith("number", "INC"), isEmpty("assigned_to"), isNotEmpty("caller_id"),
				ge("sys_created_on", Instant.parse("2026-11-29T18:30:00Z")));

		assertEquals("active=true^state!=7^priorityIN1,2^short_descriptionLIKEprinter^numberSTARTSWITHINC"
				+ "^assigned_toISEMPTY^caller_idISNOTEMPTY^sys_created_on>=2026-11-29 18:30:00^ORDERBYsys_id",
				translator.translate(criteria, List.of()));
	}

	@Test
	void sortingAndSystemFields()
	{
		assertEquals("ORDERBYDESCsys_created_on^ORDERBYnumber^ORDERBYsys_id", translator.translate(null,
				List.of(Sort.desc(SysAttr.CREATED_ON.attribute()), Sort.asc("number"))));
		assertEquals("ORDERBYsys_id", translator.translate(null, List.of(Sort.asc("$id"))));
	}

	@Test
	void orGroups()
	{
		assertEquals("active=true^priority=1^ORpriority=2", translator.criteria(and(eq("active", true), or(eq("priority", 1), eq("priority", 2)))));
		assertEquals("priority=1^state=2^NQpriority=2", translator.criteria(or(and(eq("priority", 1), eq("state", 2)), eq("priority", 2))));
		assertEquals("impact>1^impact<=3", translator.criteria(and(gt("impact", 1), le("impact", 3))));
		assertEquals("impact>=2^impact<=3", translator.criteria(between("impact", 2, 3)));
	}

	@Test
	void negatedRange()
	{
		assertEquals("priority<3", translator.criteria(not(ge("priority", 3))));
		assertEquals("priority>3", translator.criteria(not(le("priority", 3))));
	}

	@Test
	void unsupportedNesting()
	{
		assertThrows(NotSupportedException.class, () -> translator.criteria(and(eq("a", 1), or(and(eq("b", 1), eq("c", 1)), eq("d", 1)))));
		assertThrows(NotSupportedException.class, () -> translator.criteria(not(and(eq("a", 1), eq("b", 1)))));
	}

	@Test
	void injectionIsRejected()
	{
		assertThrows(ValidationException.class, () -> translator.criteria(eq("short_description", "x^ORactive=false")));
		assertThrows(ValidationException.class, () -> translator.criteria(eq("active=true^ORx", "1")));
		assertThrows(ValidationException.class, () -> translator.criteria(in("number", "a,b")));
	}

	@Test
	void nativeQueryTieBreaker()
	{
		assertEquals("active=true^ORDERBYsys_id", translator.withTieBreaker("active=true"));
		assertEquals("active=true^ORDERBYDESCsys_id", translator.withTieBreaker("active=true^ORDERBYDESCsys_id"));
		assertEquals("ORDERBYsys_id", translator.withTieBreaker(""));
	}
}
