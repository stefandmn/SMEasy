package org.smeasy.core.api.query;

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

import java.math.BigDecimal;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link Criteria#parse(String)}: the pseudo-SQL criteria.
 */
class QueryParserTest
{
	@Test
	void andOrAndPrecedence()
	{
		Criteria criteria = Criteria.parse("'active' = true AND ('priority' = 1 OR priority = 2) AND '$createdOn' > \"2026-01-01 00:00:00\"");
		assertEquals("AND[active EQ [true], OR[priority EQ [1], priority EQ [2]], $createdOn GT [2026-01-01 00:00:00]]", criteria.toString());

		assertEquals("OR[AND[a EQ [1], b EQ [2]], c EQ [3]]", Criteria.parse("a = 1 and b = 2 or c = 3").toString(), "AND binds tighter than OR");
		assertEquals("NOT[a EQ [1]]", Criteria.parse("NOT a = 1").toString());
		assertEquals("a EQ [1]", Criteria.parse(" ( ( a=1 ) ) ").toString());
	}

	@Test
	void operatorsAndValues()
	{
		assertEquals("Short Description LIKE [printer]", Criteria.parse("'Short Description' LIKE \"%printer%\"").toString());
		assertEquals("number STARTS_WITH [INC00]", Criteria.parse("number LIKE \"INC00%\"").toString());
		assertEquals("NOT[a LIKE [x]]", Criteria.parse("a NOT LIKE \"x\"").toString());
		assertEquals("Priority IN [Critical, High]", Criteria.parse("'Priority' IN (\"Critical\", \"High\")").toString());
		assertEquals("NOT[p IN [1, 2]]", Criteria.parse("p not in (1,2)").toString());
		assertEquals("d BETWEEN [2026-01-01, 2026-02-01]", Criteria.parse("d BETWEEN \"2026-01-01\" AND \"2026-02-01\"").toString());
		assertEquals("AND[d BETWEEN [1, 5], e EQ [2]]", Criteria.parse("d BETWEEN 1 AND 5 AND e = 2").toString());
		assertEquals("x EMPTY", Criteria.parse("x IS NULL").toString());
		assertEquals("x NOT_EMPTY", Criteria.parse("x is not null").toString());
		assertEquals("x EMPTY", Criteria.parse("x = NULL").toString());
		assertEquals("x NOT_EMPTY", Criteria.parse("x <> NULL").toString());
		assertEquals("Status LT [Resolved]", Criteria.parse("'Status' < \"Resolved\"").toString());
		assertEquals("a GE [-3]", Criteria.parse("a>=-3").toString());
		assertEquals("a LE [1.5]", Criteria.parse("a <= 1.5").toString());
		assertEquals("a NE [say \"hi\"]", Criteria.parse("a != \"say \"\"hi\"\"\"").toString());
		assertEquals("a EQ [x\\]", Criteria.parse("a = \"x\\\\\"").toString(), "\\\\ is a backslash, also before the closing quote");
		assertEquals("a EQ [x\\\" OR b = \"y]", Criteria.parse("a = \"x\\\\\\\" OR b = \\\"y\"").toString(), "a value cannot close the text");
		assertEquals("a EQ [c:\\temp]", Criteria.parse("a = \"c:\\temp\"").toString(), "any other backslash is kept");

		Criteria number = Criteria.parse("a = 7");
		assertEquals(Long.valueOf(7), number.getValues().get(0));
		assertEquals(new BigDecimal("1.5"), Criteria.parse("a = 1.5").getValues().get(0));
		assertEquals(Boolean.FALSE, Criteria.parse("a = false").getValues().get(0));
		assertEquals(Arrays.asList(1L, 2L), Criteria.parse("a in (1, 2)").getValues());
	}

	@Test
	void errorsGiveThePosition()
	{
		for (String wrong : new String[]{"", "a =", "a = 'x'", "(a = 1", "a = 1 b = 2", "a ~ 1", "a IS 1", "'a = 1", "a = \"x", "a > NULL", "a NOT = 1"})
		{
			IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> Criteria.parse(wrong), wrong);
			assertTrue(wrong.isEmpty() || e.getMessage().contains("position"), e.getMessage());
		}
	}
}
