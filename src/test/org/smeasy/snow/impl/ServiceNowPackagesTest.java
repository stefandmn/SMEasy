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
import org.smeasy.core.api.exception.ItemNotFoundException;
import org.smeasy.core.api.exception.ValidationException;
import org.smeasy.shell.MemoryConnector;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link ServiceNowPackages}: the XML of an update set, on an in-memory connector with the two tables.
 */
class ServiceNowPackagesTest
{
	private static final String PAYLOAD = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><record_update table=\"sys_properties\">"
			+ "<sys_properties action=\"INSERT_OR_UPDATE\"><name>a.b</name><value>1 &lt; 2</value></sys_properties></record_update>";

	@Test
	void updateSetToXml() throws Exception
	{
		MemoryConnector memory = MemoryConnector.reset("pdi").define("sys_update_set", "name", "description", "state", "application")
				.define("sys_update_xml", "update_set", "name", "type", "target_name", "action", "payload", "sys_recorded_at", "remote_update_set");
		String set = memory.put("sys_update_set", "name", "My changes", "description", "two properties", "state", "complete", "application", "global");
		memory.put("sys_update_set", "name", "Other", "state", "in progress");
		memory.put("sys_update_xml", "update_set", set, "name", "sys_properties_1", "type", "System Property", "target_name", "a.b",
				"action", "INSERT_OR_UPDATE", "payload", PAYLOAD, "sys_recorded_at", "2");
		memory.put("sys_update_xml", "update_set", set, "name", "sys_properties_2", "type", "System Property", "target_name", "c.d",
				"action", "INSERT_OR_UPDATE", "payload", PAYLOAD, "sys_recorded_at", "1");

		ByteArrayOutputStream out = new ByteArrayOutputStream();
		assertEquals(2, new ServiceNowPackages(memory).export("My changes", out));

		Document xml = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(out.toByteArray()));
		Element unload = xml.getDocumentElement();
		assertEquals("unload", unload.getTagName());

		Element remote = (Element) unload.getElementsByTagName("sys_remote_update_set").item(0);
		String remoteId = text(remote, "sys_id");
		assertEquals("INSERT_OR_UPDATE", remote.getAttribute("action"));
		assertEquals("My changes", text(remote, "name"));
		assertEquals("loaded", text(remote, "state"));
		assertEquals(set, text(remote, "remote_sys_id"));
		assertTrue(remoteId.matches("[0-9a-f]{32}"));

		NodeList updates = unload.getElementsByTagName("sys_update_xml");
		assertEquals(2, updates.getLength());
		Element first = (Element) updates.item(0);
		assertTrue(text(first, "name").startsWith("sys_properties_"), "the order is the one of sys_recorded_at, given by the instance");
		assertEquals(remoteId, text(first, "remote_update_set"));
		assertEquals("My changes", ((Element) first.getElementsByTagName("remote_update_set").item(0)).getAttribute("display_value"));
		assertEquals("", text(first, "update_set"), "linked to no local update set");
		assertEquals(PAYLOAD, text(first, "payload"), "the payload kept as it is");
		assertTrue(text(first, "sys_id").matches("[0-9a-f]{32}"), "a new sys_id");

		assertThrows(ItemNotFoundException.class, () -> new ServiceNowPackages(memory).export("Nope", new ByteArrayOutputStream()));
		memory.put("sys_update_set", "name", "Other", "state", "complete");
		assertThrows(ValidationException.class, () -> new ServiceNowPackages(memory).export("Other", new ByteArrayOutputStream()), "a name used twice");
	}

	private static String text(Element parent, String child)
	{
		NodeList nodes = parent.getElementsByTagName(child);
		return nodes.getLength() == 0 ? null : nodes.item(0).getTextContent();
	}
}
