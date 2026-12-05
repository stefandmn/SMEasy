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
import org.smeasy.core.api.model.Attribute;
import org.smeasy.core.api.schema.AttributeDefinition;
import org.smeasy.core.api.schema.AttributeType;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Raw values written to ServiceNow.
 */
class ServiceNowValuesTest
{
	@Test
	void isoDateTimeTextOfADateTimeAttribute()
	{
		Attribute opened = new Attribute("opened_at", AttributeDefinition.of("opened_at", AttributeType.DATETIME));
		opened.setValue("2026-11-02T03:04:05Z");
		assertEquals("2026-11-02 03:04:05", ServiceNowValues.encode(opened), "a date of another platform: time kept, UTC");

		opened.setValue("2026-11-02T05:04:05+02:00");
		assertEquals("2026-11-02 03:04:05", ServiceNowValues.encode(opened));

		opened.setValue("2026-11-02 03:04:05");
		assertEquals("2026-11-02 03:04:05", ServiceNowValues.encode(opened), "the format of ServiceNow as it is");

		Attribute text = new Attribute("short_description", AttributeDefinition.of("short_description", AttributeType.TEXT));
		text.setValue("2026-11-02T03:04:05Z");
		assertEquals("2026-11-02T03:04:05Z", ServiceNowValues.encode(text), "a text attribute keeps its text");
	}
}
