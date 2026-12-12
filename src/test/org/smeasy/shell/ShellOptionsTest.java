package org.smeasy.shell;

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

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Parsing of shell options: positional arguments, flags, pairs, nested options.
 */
class ShellOptionsTest
{
	@Test
	void argumentsFlagsValuesAndPairs()
	{
		ShellOptions options = ShellOptions.parse("pdi", "incident", "-limit", "-5", "-force", "-D", "short_description=a=b", "-Q", "Short Description=x",
				"--select", "number,state", "-total");

		assertEquals(List.of("pdi", "incident"), options.arguments());
		assertEquals(-5, options.getInt("limit", 0));
		assertTrue(options.flag("force"));
		assertTrue(options.flag("total"));
		assertFalse(options.flag("missing"));
		assertEquals("a=b", options.pairs("D.").get("short_description"));
		assertEquals("x", options.pairs("Q.").get("Short Description"));
		assertEquals(List.of("number", "state"), options.getList("select"));
		assertEquals("incident", options.argument(1, "item"));
		assertEquals("pdi", ShellOptions.parse("-config", "pdi").argument(0, "config"));

		assertThrows(ShellException.class, () -> ShellOptions.parse("-D", "novalue"));
		assertThrows(ShellException.class, () -> options.getInt("select", 0));
		assertThrows(ShellException.class, () -> options.required("item"));
	}

	@Test
	void descendingSortsAndKeyEqualsValue()
	{
		ShellOptions options = ShellOptions.parse("-sort", "-Submit Date", "-limit", "3");
		assertEquals("-Submit Date", options.get("sort"), "a value with a space is not an option");
		assertEquals("3", options.get("limit"));

		options = ShellOptions.parse("-sort", "-number,state", "-force");
		assertEquals("-number,state", options.get("sort"), "the value of -sort may start with a minus");
		assertTrue(options.flag("force"));

		options = ShellOptions.parse("-sort=-number", "-limit=5", "-D", "a=b");
		assertEquals("-number", options.get("sort"));
		assertEquals("5", options.get("limit"));
		assertEquals("b", options.pairs("D.").get("a"), "-D keeps its attr=value pair");
	}

	@Test
	void nestedOptionsInheritWhatTheParentDoesNotUse()
	{
		ShellOptions options = ShellOptions.parse("-file", "a.csv", "-config", "pdi", "-item", "incident", "-call", "data", "-op", "create",
				"-D", "a=${A}", "-call.item", "task", "-call.D", "b=${B}", "-call.call.op", "delete");

		ShellOptions nested = options.nested("call", new HashSet<>(Arrays.asList("file", "call")));
		assertFalse(nested.has("file"));
		assertEquals("pdi", nested.get("config"));
		assertEquals("task", nested.get("item"), "prefixed options override");
		assertEquals("create", nested.get("op"));
		assertEquals(Map.of("a", "${A}", "b", "${B}"), nested.pairs("D."));
		assertEquals("delete", nested.get("call.op"), "deeper levels keep their prefix");
		assertFalse(nested.has("call"));

		ShellOptions data = options.nested("call", new HashSet<>(Arrays.asList("op", "D", "call", "file")));
		assertEquals(Map.of("b", "${B}"), data.pairs("D."), "pairs of an own key are not inherited");
	}

	@Test
	void argumentsAndOptionsInAnyOrder()
	{
		ShellOptions options = ShellOptions.parse("-config", "pdi", "-total", "incident", "-Q", "active=true", "-header", "42", "-force", "false");
		assertEquals(Arrays.asList("incident", "42"), options.arguments());
		assertEquals("pdi", options.get("config"));
		assertTrue(options.flag("total"));
		assertTrue(options.flag("header"));
		assertFalse(options.flag("force"));
		assertEquals("true", options.get("Q.active"));

		ShellOptions nested = ShellOptions.parse("-call.force", "x");
		assertEquals(Arrays.asList("x"), nested.arguments());
	}
}
