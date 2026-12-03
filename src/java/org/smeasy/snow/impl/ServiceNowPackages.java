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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smeasy.core.api.Connector;
import org.smeasy.core.api.exception.ItemNotFoundException;
import org.smeasy.core.api.exception.ServerException;
import org.smeasy.core.api.exception.ValidationException;
import org.smeasy.core.api.model.Attribute;
import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.query.Criteria;
import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.core.api.query.SysAttr;
import org.smeasy.core.spi.PackageSupport;

import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.io.OutputStream;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Update sets of ServiceNow as packages ({@link PackageSupport}), read with the Table API only.
 * <p>
 * The export is the XML file of the platform ("Export to XML" of an update set): an <code>unload</code> with one
 * <code>sys_remote_update_set</code> (a new sys_id, <code>remote_sys_id</code> = the exported update set, state
 * <code>loaded</code>) and the <code>sys_update_xml</code> records of the update set, each with a new sys_id, linked to
 * the remote update set and to no local update set, so that the file can be imported anywhere, also into the instance
 * it comes from, without touching the original records. Fields are written in name order, as the platform does.
 */
public final class ServiceNowPackages
{
	private static final Logger log = LoggerFactory.getLogger(ServiceNowPackages.class);

	private static final String SETS = "sys_update_set";
	private static final String UPDATES = "sys_update_xml";
	private static final Pattern SYS_ID = Pattern.compile("[0-9a-f]{32}");
	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC);

	private final Connector connector;

	/**
	 * Create the package support of a connector.
	 *
	 * @param connector ServiceNow connector reading the tables
	 */
	public ServiceNowPackages(Connector connector)
	{
		this.connector = connector;
	}

	/**
	 * Get the update sets.
	 *
	 * @param filter text the names contain, <code>null</code> for all
	 * @return update sets, sorted by name
	 */
	public List<PackageSupport.Package> packages(String filter)
	{
		String query = (filter != null && !filter.trim().isEmpty() ? "nameLIKE" + filter.trim() + "^" : "") + "ORDERBYname";
		List<PackageSupport.Package> packages = new ArrayList<>();

		try (Stream<CoreItem> sets = connector.stream(ItemQuery.nativeQuery(SETS, query).select("name", "state", "description", "application.name")))
		{
			sets.forEach(set -> packages.add(new PackageSupport.Package(set.getId(), text(set, "name"), text(set, "state"), text(set, "application.name"), text(set, "description"))));
		}

		return packages;
	}

	/**
	 * Export an update set to its XML file.
	 *
	 * @param name sys_id or name of the update set (a name must be unique)
	 * @param out  stream receiving the XML
	 * @return number of <code>sys_update_xml</code> records exported
	 */
	public int export(String name, OutputStream out)
	{
		CoreItem set = find(name);
		String remote = guid();
		log.debug("[{}] export of update set '{}' ({}) as remote update set {}", connector.name(), text(set, "name"), set.getId(), remote);
		int count = 0;

		try
		{
			XMLStreamWriter xml = XMLOutputFactory.newInstance().createXMLStreamWriter(out, "UTF-8");
			xml.writeStartDocument("UTF-8", "1.0");
			xml.writeStartElement("unload");
			xml.writeAttribute("unload_date", DATE.format(Instant.now()));
			xml.writeCharacters("\n");

			writeRemoteSet(xml, set, remote);

			ItemQuery updates = ItemQuery.of(UPDATES).where(Criteria.eq("update_set", set.getId())).orderBy("sys_recorded_at");
			try (Stream<CoreItem> records = connector.stream(updates))
			{
				Iterator<CoreItem> i = records.iterator();
				while (i.hasNext())
				{
					writeUpdate(xml, i.next(), remote, text(set, "name"));
					count++;
				}
			}

			xml.writeEndElement();
			xml.writeCharacters("\n");
			xml.writeEndDocument();
			xml.flush();
		}
		catch (XMLStreamException e)
		{
			throw new ServerException("Cannot write the XML of update set " + name + ": " + e.getMessage(), null, e);
		}

		return count;
	}

	private CoreItem find(String name)
	{
		ItemQuery query = ItemQuery.of(SETS).select("name", "description", "state", "application", "application.name", "application.scope", "parent", "release_date").limit(2);
		List<CoreItem> found = connector.search(query.where(SYS_ID.matcher(name).matches() ? Criteria.eq(SysAttr.ID.attribute(), name) : Criteria.eq("name", name))).items();

		if (found.isEmpty()) throw new ItemNotFoundException("No update set '" + name + "'");

        if (found.size() > 1)
		{
			List<String> ids = new ArrayList<>();
			for (CoreItem set : connector.search(ItemQuery.of(SETS).where(Criteria.eq("name", name)).select("name").limit(20)).items()) ids.add(set.getId());
			throw new ValidationException("Several update sets are named '" + name + "': give the sys_id (" + String.join(", ", ids) + ")", Collections.emptyList());
		}

		return found.get(0);
	}

	private void writeRemoteSet(XMLStreamWriter xml, CoreItem set, String remote) throws XMLStreamException
	{
		String now = DATE.format(Instant.now());
		String application = text(set, "application");
		String applicationName = text(set, "application.name");

		Map<String, String> fields = new TreeMap<>();
		for (String empty : new String[]{"application_version", "collisions", "commit_date", "deleted", "inserted", "origin_sys_id", "remote_parent_id", "summary", "updated"})
		{
			fields.put(empty, "");
		}

		fields.put("application", application);
		fields.put("application_name", applicationName);
		fields.put("application_scope", text(set, "application.scope"));
		fields.put("description", text(set, "description"));
		fields.put("name", text(set, "name"));
		fields.put("release_date", text(set, "release_date"));
		fields.put("remote_sys_id", set.getId());
		fields.put("state", "loaded");
		fields.put("sys_class_name", "sys_remote_update_set");
		fields.put("sys_created_by", nonNull(set.getCreatedBy()));
		fields.put("sys_created_on", now);
		fields.put("sys_id", remote);
		fields.put("sys_mod_count", "0");
		fields.put("sys_updated_by", nonNull(set.getModifiedBy()));
		fields.put("sys_updated_on", now);

		Map<String, String> references = new TreeMap<>();
		references.put("application", applicationName);

        for (String reference : new String[]{"parent", "remote_base_update_set", "update_set", "update_source"})
		{
			fields.put(reference, "");
			references.put(reference, "");
		}

		writeRecord(xml, "sys_remote_update_set", fields, references);
	}

	private void writeUpdate(XMLStreamWriter xml, CoreItem update, String remote, String setName) throws XMLStreamException
	{
		Map<String, String> fields = new TreeMap<>();
		for (Attribute attribute : update.getAttributes()) fields.put(attribute.getName(), value(attribute.getValue()));

		fields.put("sys_id", guid());
		fields.put("sys_created_by", nonNull(update.getCreatedBy()));
		fields.put("sys_created_on", update.getCreatedOn() != null ? DATE.format(update.getCreatedOn()) : "");
		fields.put("sys_updated_by", nonNull(update.getModifiedBy()));
		fields.put("sys_updated_on", update.getModifiedOn() != null ? DATE.format(update.getModifiedOn()) : "");

        // linked to the remote update set of the file only
		fields.put("update_set", "");
		fields.put("remote_update_set", remote);

		Map<String, String> references = new TreeMap<>();
		references.put("update_set", "");
		references.put("remote_update_set", setName);

		writeRecord(xml, UPDATES, fields, references);
	}

	private static void writeRecord(XMLStreamWriter xml, String table, Map<String, String> fields, Map<String, String> references) throws XMLStreamException
	{
		xml.writeStartElement(table);
		xml.writeAttribute("action", "INSERT_OR_UPDATE");
		xml.writeCharacters("\n");

		for (Map.Entry<String, String> field : fields.entrySet())
		{
			String display = references.get(field.getKey());
			if (field.getValue().isEmpty())
			{
				xml.writeEmptyElement(field.getKey());
				if (display != null) xml.writeAttribute("display_value", display);
			}
			else
			{
				xml.writeStartElement(field.getKey());

                if (display != null) xml.writeAttribute("display_value", display);
				xml.writeCharacters(field.getValue());
				xml.writeEndElement();
			}

			xml.writeCharacters("\n");
		}

		xml.writeEndElement();
		xml.writeCharacters("\n");
	}

	private static String text(CoreItem item, String attribute)
	{
		return value(item.get(attribute));
	}

	private static String value(Object value)
	{
		return value == null ? "" : String.valueOf(value);
	}

	private static String nonNull(String value)
	{
		return value != null ? value : "";
	}

	private static String guid()
	{
		return UUID.randomUUID().toString().replace("-", "").toLowerCase(Locale.ROOT);
	}
}
