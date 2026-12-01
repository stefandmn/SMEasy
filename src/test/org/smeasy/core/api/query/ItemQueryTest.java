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
import org.smeasy.core.api.model.CoreItem;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ItemQueryTest
{
	@Test
	void queryByExampleUsesModifiedAttributes()
	{
		CoreItem example = CoreItem.of("incident").set("state", 2).set("assigned_to", null);
		ItemQuery query = ItemQuery.from(example);

		assertEquals("incident", query.getName());
		assertEquals(Criteria.and(Criteria.eq("state", 2), Criteria.isEmpty("assigned_to")), query.getCriteria());
	}

	@Test
	void exampleWithoutModifiedAttributeIsRejected()
	{
		assertThrows(IllegalStateException.class, () -> ItemQuery.from(CoreItem.of("incident")));
	}

	@Test
	void exampleWithIdIsRejected()
	{
		CoreItem example = CoreItem.of("incident").setId("abc").set("state", 2);
		assertThrows(IllegalStateException.class, () -> ItemQuery.from(example));
	}

	@Test
	void andFlattensCriteria()
	{
		ItemQuery query = ItemQuery.of("ecc_queue")
				.where(Criteria.eq("agent", "pontis"))
				.and(Criteria.eq("queue", "output"))
				.and(Criteria.eq("state", "ready"));

		assertEquals(Criteria.Operator.AND, query.getCriteria().getOperator());
		assertEquals(3, query.getCriteria().getChildren().size());
	}

	@Test
	void sortingWithSystemFields()
	{
		ItemQuery query = ItemQuery.of("incident").orderBy(SysAttr.CREATED_ON.attribute()).orderByDesc("priority");

		assertEquals(Arrays.asList(ItemQuery.Sort.asc("$createdOn"), new ItemQuery.Sort("priority", true)), query.getSorts());
		assertEquals(SysAttr.CREATED_ON, SysAttr.fromAttribute(query.getSorts().get(0).attribute()));
		assertNull(SysAttr.fromAttribute(query.getSorts().get(1).attribute()));
	}

	@Test
	void settersChangeTheQueryAndCopiesAreIndependent()
	{
		ItemQuery base = ItemQuery.of("incident");
		ItemQuery copy = base.copy();
		base.orderBy("number").limit(5);

		assertEquals(1, base.getSorts().size());
		assertEquals(5, base.getLimit());
		assertTrue(copy.getSorts().isEmpty());
		assertEquals(ItemQuery.DEFAULT_LIMIT, copy.getLimit());
	}

	@Test
	void nativeQueryCannotTakeCriteria()
	{
		ItemQuery query = ItemQuery.nativeQuery("incident", "active=true");

		assertEquals("active=true", query.getNativeQuery());
		assertNull(query.getCriteria());
		assertThrows(IllegalStateException.class, () -> query.where(Criteria.eq("a", 1)));
	}

	@Test
	void criteriaFactories()
	{
		assertEquals(Criteria.Operator.EMPTY, Criteria.eq("a", null).getOperator());
		assertEquals(Criteria.Operator.NOT_EMPTY, Criteria.neq("a", null).getOperator());
		assertEquals(Criteria.Operator.NE, Criteria.neq("a", 1).getOperator());
		assertEquals(Arrays.<Object>asList(1, 5), Criteria.between("a", 1, 5).getValues());
		assertEquals("a", Criteria.startsWith("a", "x").getAttribute());
		assertEquals("x", Criteria.startsWith("a", "x").getValue());
		assertTrue(Criteria.not(Criteria.eq("a", 1)).isGroup());
		assertThrows(IllegalArgumentException.class, () -> Criteria.in("a", Collections.emptyList()));
		assertThrows(IllegalArgumentException.class, () -> Criteria.gt("a", null));
	}

	@Test
	void paging()
	{
		ItemQuery first = ItemQuery.of("incident").limit(2);
		assertEquals(0, first.getOffset());
		assertEquals(2, first.next().getOffset());
		assertEquals(4, first.next().next().getOffset());
		assertEquals(0, first.getOffset(), "next() returns a copy");
		assertThrows(IllegalArgumentException.class, () -> first.limit(0));
		assertThrows(IllegalArgumentException.class, () -> first.offset(-1));

		assertTrue(new ItemPage<>(Arrays.asList(1, 2), first, null).hasNext());
		assertFalse(new ItemPage<>(Arrays.asList(1), first, null).hasNext());
		assertFalse(new ItemPage<>(Arrays.asList(1, 2), first, 2L).hasNext());
		assertTrue(new ItemPage<>(Arrays.asList(1, 2), first, 3L).hasNext());
		assertEquals(2, new ItemPage<>(Arrays.asList(1, 2), first, null).next().getOffset());
	}

	@Test
	void attributeSelection()
	{
		ItemQuery all = ItemQuery.of("incident");
		assertNull(all.getAttributes());
		assertFalse(all.isWithDisplayValues());

		ItemQuery selected = ItemQuery.of("incident").select("number", "state").withAttachments().withDisplayValues();
		assertEquals(Arrays.asList("number", "state"), selected.getAttributes());
		assertTrue(selected.isWithAttachments());
		assertTrue(selected.isWithDisplayValues());
		assertTrue(ItemQuery.of("incident").select().getAttributes().isEmpty(), "no names: system fields only");
	}
}
