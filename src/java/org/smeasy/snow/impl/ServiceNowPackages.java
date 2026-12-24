package org.smeasy.snow.impl;

/*
 * Copyright (c) 2026-2027 SMEasy Runtime
 *
 * This library, SMEasy Runtime and API for ServiceNow and BMC Helix,
 * is free software ("Licensed Software"); you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software Foundation;
 * either version 3 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * including but not limited to, the implied warranty of MERCHANTABILITY, NONINFRINGEMENT,
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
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
 * <p>
 * A scoped application is exported the same way, as "Publish to Update Set" of Studio gives it, but from the
 * current version of each of its objects (<code>sys_update_version</code>, state <code>current</code>): one
 * <code>sys_update_xml</code> record per object, its payload as the platform keeps it. Deleted objects are exported
 * as deletions only when they were part of the previous release, so that the file carries no history of the
 * development. Nothing is written on the instance.
 */
public final class ServiceNowPackages
{
	private static final Logger log = LoggerFactory.getLogger(ServiceNowPackages.class);

	private static final String SETS = "sys_update_set";
	private static final String UPDATES = "sys_update_xml";
	private static final String VERSIONS = "sys_update_version";
	private static final String APPS = "sys_app";
	private static final String DELETE = "DELETE";
	private static final String[] VERSION_FIELDS = {"name", "action", "type", "payload", "payload_hash", "record_name", "update_guid", "update_guid_history", "sys_recorded_at"};
	/** First element of a payload after <code>record_update</code>: the record, or the list or table definition. */
	private static final Pattern RECORD = Pattern.compile("<record_update[^>]*>\\s*<(\\w+)([^>]*)>");
	private static final Pattern CDATA = Pattern.compile("<!\\[CDATA\\[.*?]]>", Pattern.DOTALL);
	private static final Pattern TABLE_ATTRIBUTE = Pattern.compile("\\stable=\"([^\"]*)\"");
	private static final Pattern VIEW_ATTRIBUTE = Pattern.compile("\\sview=\"([^\"]*)\"");
	private static final Pattern TABLE_FIELD = Pattern.compile("<(collection|table)(?: [^>]*)?>([^<]*)</\\1>");
	private static final Pattern NAME_FIELD = Pattern.compile("<name>([^<]*)</name>");
	private static final Pattern ACL_FIELD = Pattern.compile("<sys_security_acl display_value=\"([^\"]*)\"");
	private static final String DEFAULT_VIEW = "Default view";
	private static final Pattern SYS_ID = Pattern.compile("[0-9a-f]{32}");
	private static final Pattern RECORD_ID = Pattern.compile("<sys_id>([0-9a-f]{32})</sys_id>");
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
	 * Export an update set to its XML file; a name that is no update set but a scoped application (scope or
	 * sys_id) exports the application, without deletions.
	 *
	 * @param name sys_id or name of the update set (a name must be unique), or scope or sys_id of an application
	 * @param out  stream receiving the XML
	 * @return number of <code>sys_update_xml</code> records exported
	 */
	public int export(String name, OutputStream out)
	{
		CoreItem set = findOrNull(name);
		if (set == null)
		{
			if (findApplicationOrNull(name) != null) return exportApplication(name, null, out);
			throw new ItemNotFoundException("No update set or application '" + name + "'");
		}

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

	/**
	 * Export a scoped application to the XML file of an update set, as "Publish to Update Set" gives it.
	 *
	 * @param application sys_id or scope of the application
	 * @param previous    updates of the previous release, name and payload: those deleted since are exported as
	 *                    deletions; <code>null</code> or empty for no deletions
	 * @param out         stream receiving the XML
	 * @return number of <code>sys_update_xml</code> records exported
	 */
	public int exportApplication(String application, Map<String, String> previous, OutputStream out)
	{
		CoreItem app = findApplication(application);
		String remote = guid();
		String name = text(app, "name");
		log.debug("[{}] export of application '{}' ({}) as remote update set {}", connector.name(), name, app.getId(), remote);

		// the current version of each object, the latest one when there are several
		Map<String, CoreItem> objects = new LinkedHashMap<>();
		String query = "application=" + app.getId() + "^state=current^ORDERBYsys_recorded_at";
		try (Stream<CoreItem> versions = connector.stream(ItemQuery.nativeQuery(VERSIONS, query).select(VERSION_FIELDS)))
		{
			versions.forEach(version ->
			{
				String update = text(version, "name");
				objects.remove(update);
				objects.put(update, version);
			});
		}

		// one object per record: when the update name of a record changed (an index whose name follows its columns),
		// the record keeps a current version under each name; only the latest one is exported, the older names are
		// neither exported nor deleted
		Map<String, String> records = new HashMap<>();
		Set<String> superseded = new HashSet<>();
		for (CoreItem version : objects.values())
		{
			String record = recordKey(text(version, "payload"));
			if (record == null) continue;

			String older = records.put(record, text(version, "name"));
			if (older != null) superseded.add(older);
		}
		objects.keySet().removeAll(superseded);
		if (!superseded.isEmpty()) log.debug("[{}] {} older update name(s) of records left out: {}", connector.name(), superseded.size(), superseded);

		int count = 0;

		try
		{
			XMLStreamWriter xml = XMLOutputFactory.newInstance().createXMLStreamWriter(out, "UTF-8");
			xml.writeStartDocument("UTF-8", "1.0");
			xml.writeStartElement("unload");
			xml.writeAttribute("unload_date", DATE.format(Instant.now()));
			xml.writeCharacters("\n");

			writeRemoteApplication(xml, app, remote);

			for (CoreItem version : objects.values())
			{
				boolean deleted = DELETE.equals(text(version, "action"));
				if (deleted && (previous == null || !previous.containsKey(text(version, "name")))) continue;

				writeVersion(xml, version, app, remote);
				count++;
			}

			// objects of the previous release without any version left on the instance: deleted, from its payload
			if (previous != null)
			{
				for (Map.Entry<String, String> update : previous.entrySet())
				{
					if (objects.containsKey(update.getKey()) || superseded.contains(update.getKey())) continue;
					String record = recordKey(update.getValue());
					if (record != null && records.containsKey(record)) continue;

					writeDeletion(xml, update.getKey(), update.getValue(), app, remote);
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
			throw new ServerException("Cannot write the XML of application " + application + ": " + e.getMessage(), null, e);
		}

		return count;
	}

	/**
	 * Record of an update payload, table and sys_id, when the payload holds one record (a single <code>sys_id</code>);
	 * <code>null</code> for a list, a table definition or a set of records.
	 */
	private static String recordKey(String payload)
	{
		if (payload == null) return null;

		Matcher record = RECORD.matcher(payload);
		if (!record.find()) return null;

		Matcher id = RECORD_ID.matcher(payload);
		if (!id.find()) return null;
		String sysId = id.group(1);

		return id.find() ? null : record.group(1) + ":" + sysId;
	}

	private CoreItem findApplication(String application)
	{
		CoreItem app = findApplicationOrNull(application);
		if (app == null) throw new ItemNotFoundException("No application '" + application + "'");

		return app;
	}

	private CoreItem findApplicationOrNull(String application)
	{
		ItemQuery query = ItemQuery.of(APPS).select("name", "scope", "version", "short_description").limit(2);
		List<CoreItem> found = connector.search(query.where(SYS_ID.matcher(application).matches() ? Criteria.eq(SysAttr.ID.attribute(), application) : Criteria.eq("scope", application))).items();

		return found.isEmpty() ? null : found.get(0);
	}

	private void writeRemoteApplication(XMLStreamWriter xml, CoreItem app, String remote) throws XMLStreamException
	{
		String now = DATE.format(Instant.now());

		Map<String, String> fields = new TreeMap<>();
		for (String empty : new String[]{"collisions", "commit_date", "deleted", "inserted", "origin_sys_id", "release_date", "remote_parent_id", "summary", "updated"})
		{
			fields.put(empty, "");
		}

		fields.put("application", app.getId());
		fields.put("application_name", text(app, "name"));
		fields.put("application_scope", text(app, "scope"));
		fields.put("application_version", text(app, "version"));
		fields.put("description", text(app, "short_description"));
		fields.put("name", text(app, "name"));
		fields.put("remote_sys_id", app.getId());
		fields.put("state", "loaded");
		fields.put("sys_class_name", "sys_remote_update_set");
		fields.put("sys_created_by", nonNull(app.getModifiedBy()));
		fields.put("sys_created_on", now);
		fields.put("sys_id", remote);
		fields.put("sys_mod_count", "0");
		fields.put("sys_updated_by", nonNull(app.getModifiedBy()));
		fields.put("sys_updated_on", now);

		Map<String, String> references = new TreeMap<>();
		references.put("application", text(app, "name"));

		for (String reference : new String[]{"parent", "remote_base_update_set", "update_set", "update_source"})
		{
			fields.put(reference, "");
			references.put(reference, "");
		}

		writeRecord(xml, "sys_remote_update_set", fields, references);
	}

	private void writeVersion(XMLStreamWriter xml, CoreItem version, CoreItem app, String remote) throws XMLStreamException
	{
		String payload = text(version, "payload");

		Map<String, String> fields = new TreeMap<>();
		fields.put("action", text(version, "action"));
		fields.put("application", app.getId());
		fields.put("category", "customer");
		fields.put("comments", "");
		fields.put("name", text(version, "name"));
		fields.put("payload", payload);
		fields.put("payload_hash", text(version, "payload_hash"));
		fields.put("remote_update_set", remote);
		fields.put("replace_on_upgrade", "false");
		fields.put("sys_created_by", nonNull(version.getCreatedBy()));
		fields.put("sys_created_on", version.getCreatedOn() != null ? DATE.format(version.getCreatedOn()) : "");
		fields.put("sys_id", guid());
		fields.put("sys_mod_count", "0");
		fields.put("sys_recorded_at", text(version, "sys_recorded_at"));
		fields.put("sys_updated_by", nonNull(version.getModifiedBy()));
		fields.put("sys_updated_on", version.getModifiedOn() != null ? DATE.format(version.getModifiedOn()) : "");
		String[] tableAndView = tableAndView(payload);
		fields.put("table", tableAndView[0]);
		fields.put("target_name", text(version, "record_name"));
		fields.put("type", text(version, "type"));
		fields.put("update_domain", "global");
		fields.put("update_guid", text(version, "update_guid"));
		fields.put("update_guid_history", text(version, "update_guid_history"));
		fields.put("update_set", "");
		fields.put("view", tableAndView[1]);

		Map<String, String> references = new TreeMap<>();
		references.put("application", text(app, "name"));
		references.put("remote_update_set", text(app, "name"));
		references.put("update_set", "");

		writeRecord(xml, UPDATES, fields, references);
	}

	/**
	 * Deletion of an object of the previous release that has no version left on the instance: its payload in the
	 * previous release, with the action <code>DELETE</code>.
	 */
	private void writeDeletion(XMLStreamWriter xml, String name, String payload, CoreItem app, String remote) throws XMLStreamException
	{
		String now = DATE.format(Instant.now());
		String deleted = payload.replaceFirst("action=\"INSERT_OR_UPDATE\"", "action=\"DELETE\"");
		String[] tableAndView = tableAndView(deleted);

		Map<String, String> fields = new TreeMap<>();
		fields.put("action", DELETE);
		fields.put("application", app.getId());
		fields.put("category", "customer");
		fields.put("comments", "");
		fields.put("name", name);
		fields.put("payload", deleted);
		fields.put("payload_hash", String.valueOf(deleted.hashCode()));
		fields.put("remote_update_set", remote);
		fields.put("replace_on_upgrade", "false");
		fields.put("sys_created_by", nonNull(app.getModifiedBy()));
		fields.put("sys_created_on", now);
		fields.put("sys_id", guid());
		fields.put("sys_mod_count", "0");
		fields.put("sys_recorded_at", "");
		fields.put("sys_updated_by", nonNull(app.getModifiedBy()));
		fields.put("sys_updated_on", now);
		fields.put("table", tableAndView[0]);
		fields.put("target_name", "");
		fields.put("type", "");
		fields.put("update_domain", "global");
		fields.put("update_guid", "");
		fields.put("update_guid_history", "");
		fields.put("update_set", "");
		fields.put("view", tableAndView[1]);

		Map<String, String> references = new TreeMap<>();
		references.put("application", text(app, "name"));
		references.put("remote_update_set", text(app, "name"));
		references.put("update_set", "");

		writeRecord(xml, UPDATES, fields, references);
	}

	/**
	 * Table and view of the object of an update, as the update set lists them: the <code>table</code> and
	 * <code>view</code> attributes of a list or dictionary definition, else the table field of the record (the
	 * name of a table or an access control); a form layout is in the default view unless it names one.
	 */
	private static String[] tableAndView(String payload)
	{
		String record = CDATA.matcher(payload).replaceAll("");
		Matcher first = RECORD.matcher(record);
		if (!first.find()) return new String[]{"", ""};

		String tag = first.group(1);
		Matcher tableAttribute = TABLE_ATTRIBUTE.matcher(first.group(2));
		Matcher viewAttribute = VIEW_ATTRIBUTE.matcher(first.group(2));

		String view = "";
		if (viewAttribute.find()) view = viewAttribute.group(1).isEmpty() ? DEFAULT_VIEW : viewAttribute.group(1);
		else if (tag.equals("sys_ui_section") || tag.equals("sys_ui_form_sections") || tag.equals("sys_ui_related_list")) view = DEFAULT_VIEW;

		String table;
		if (tableAttribute.find()) table = tableAttribute.group(1);
		else if (tag.equals("sys_db_object")) table = group(NAME_FIELD, record, 1);
		else if (tag.equals("sys_security_acl")) table = tableOf(group(NAME_FIELD, record, 1));
		else if (tag.equals("sys_security_acl_role")) table = tableOf(group(ACL_FIELD, record, 1));
		else table = group(TABLE_FIELD, record, 2);

		return new String[]{table, view};
	}

	/** Table of an access control name: <code>table</code> or <code>table.field</code>. */
	private static String tableOf(String acl)
	{
		int dot = acl.indexOf('.');
		return dot > 0 ? acl.substring(0, dot) : acl;
	}

	private static String group(Pattern pattern, String text, int group)
	{
		Matcher matcher = pattern.matcher(text);
		return matcher.find() ? nonNull(matcher.group(group)) : "";
	}

	private CoreItem findOrNull(String name)
	{
		ItemQuery query = ItemQuery.of(SETS).select("name", "description", "state", "application", "application.name", "application.scope", "parent", "release_date").limit(2);
		List<CoreItem> found = connector.search(query.where(SYS_ID.matcher(name).matches() ? Criteria.eq(SysAttr.ID.attribute(), name) : Criteria.eq("name", name))).items();

		if (found.isEmpty()) return null;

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
