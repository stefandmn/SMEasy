package org.smeasy.shell;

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

import org.smeasy.core.api.Connector;
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.exception.NotSupportedException;
import org.smeasy.core.api.model.AttachmentAttribute;
import org.smeasy.core.api.model.AttachmentContent;
import org.smeasy.core.api.model.Attribute;
import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.query.Criteria;
import org.smeasy.core.api.query.ItemPage;
import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.core.api.query.SysAttr;
import org.smeasy.core.api.schema.AttributeDefinition;
import org.smeasy.core.api.schema.AttributeType;
import org.smeasy.core.api.schema.ItemType;
import org.smeasy.core.spi.ConnectorProvider;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * In-memory connector of the shell tests (type <code>memory</code>): item types with text attributes, criteria
 * EQ / GT / EMPTY / AND, native queries <code>attr=value^attr=value</code>, ids <code>0001</code>, ... Instances are
 * shared by name, so a connector created from a file by the command line sees the data of the test.
 */
public final class MemoryConnector implements Connector
{
	private static final Map<String, MemoryConnector> INSTANCES = new ConcurrentHashMap<>();

	private final String name;
	private final Map<String, ItemType> types = new TreeMap<>();
	private final Map<String, TreeMap<String, Map<String, Object>>> data = new TreeMap<>();
	private int next;
	int searches;
	int updates;
	int uploads;
	/** Creator and creation time of the last item given to merge (before the merge). */
	String mergedBy;
	Instant mergedOn;

	/** Attachments: item type, record id, attachment field, file name (the content is the file name) */
	private final Map<String, Map<String, Map<String, String>>> files = new ConcurrentHashMap<>();

	private MemoryConnector(String name)
	{
		this.name = name;
	}

	/**
	 * Get (or create) the connector of a name, emptied.
	 *
	 * @param name connector name
	 * @return connector
	 */
	public static MemoryConnector reset(String name)
	{
		MemoryConnector connector = new MemoryConnector(name);
		INSTANCES.put(name, connector);
		return connector;
	}

	/**
	 * Get the connector of a name.
	 *
	 * @param name connector name
	 * @return connector, <code>null</code> if none
	 */
	public static MemoryConnector get(String name)
	{
		return INSTANCES.get(name);
	}

	/**
	 * Define an item type; attributes ending with <code>!</code> are read-only.
	 *
	 * @param item       item type
	 * @param attributes attribute names
	 * @return this connector
	 */
	public MemoryConnector define(String item, String... attributes)
	{
		List<AttributeDefinition> definitions = new ArrayList<>();
		for (String attribute : attributes)
		{
			boolean readOnly = attribute.endsWith("!");
			String attr = readOnly ? attribute.substring(0, attribute.length() - 1) : attribute;
			definitions.add(new AttributeDefinition(attr, attr, attr, AttributeType.TEXT, "string", null, readOnly, false, null, null));
		}
		types.put(item, new ItemType(item, item, Collections.singletonList(item), definitions));
		data.put(item, new TreeMap<>());
		return this;
	}

	/**
	 * Store a record directly.
	 *
	 * @param item   item type
	 * @param values attribute values (pairs)
	 * @return id
	 */
	public String put(String item, Object... values)
	{
		Map<String, Object> record = new TreeMap<>();
		for (int i = 0; i < values.length; i += 2) record.put(String.valueOf(values[i]), values[i + 1]);
		String id = String.format("%04d", ++next);
		data.get(item).put(id, record);
		return id;
	}

	/**
	 * Store an attachment directly.
	 *
	 * @param item     item type
	 * @param id       record id
	 * @param field    attachment field
	 * @param fileName file name, also the content
	 */
	public void attach(String item, String id, String field, String fileName)
	{
		files.computeIfAbsent(item, k -> new ConcurrentHashMap<>()).computeIfAbsent(id, k -> new TreeMap<>()).put(field, fileName);
	}

	/**
	 * Get the stored attachments of a record.
	 *
	 * @param item item type
	 * @param id   record id
	 * @return file name per attachment field
	 */
	public Map<String, String> attachments(String item, String id)
	{
		return files.getOrDefault(item, Collections.emptyMap()).getOrDefault(id, Collections.emptyMap());
	}

	/**
	 * Get the stored records of an item type.
	 *
	 * @param item item type
	 * @return records by id
	 */
	public Map<String, Map<String, Object>> records(String item)
	{
		return data.get(item);
	}

	@Override
	public String type()
	{
		return "memory";
	}

	@Override
	public String name()
	{
		return name;
	}

	@Override
	public CoreItem newItem(String item)
	{
		CoreItem created = CoreItem.of(item);
		for (AttributeDefinition definition : describe(item).attributes()) created.setAttribute(new Attribute(definition.name(), definition));
		return created;
	}

	@Override
	public ItemType describe(String item)
	{
		ItemType type = types.get(item);
		if (type == null) throw new org.smeasy.core.api.exception.ItemTypeNotFoundException("No item type " + item);
		return type;
	}

	@Override
	public CoreItem read(ItemQuery select, String id)
	{
		Map<String, Object> record = data.get(select.getName()).get(id);
		return record != null ? load(CoreItem.of(select.getName()), id) : null;
	}

	private CoreItem load(CoreItem item, String id)
	{
		Map<String, Object> record = data.get(item.getName()).get(id);
		ItemType type = describe(item.getName());
		for (Map.Entry<String, Object> value : record.entrySet())
		{
			Attribute attribute = item.getAttribute(value.getKey());
			if (attribute == null)
			{
				attribute = new Attribute(value.getKey(), type.attribute(value.getKey()));
				item.setAttribute(attribute);
			}
			attribute.load(value.getValue(), null);
		}
		for (Map.Entry<String, String> file : attachments(item.getName(), id).entrySet())
		{
			byte[] content = file.getValue().getBytes(StandardCharsets.UTF_8);
			item.setAttachment(new AttachmentAttribute(file.getKey(), null, file.getKey(), file.getValue(), "text/plain", content.length, null, null,
					AttachmentContent.ofBytes(content, "text/plain")));
		}
		item.setSystemFields(id, Instant.EPOCH, "test", Instant.EPOCH, "test", null, null);
		item.markClean();
		return item;
	}

	private void upload(CoreItem item, String id)
	{
		for (AttachmentAttribute attachment : new ArrayList<>(item.getAllAttachments()))
		{
			if (!attachment.isNew()) continue;
			uploads++;
			attach(item.getName(), id, attachment.getName(), attachment.getFileName());
			item.dropAttachment(attachment.getName());
		}
	}

	@Override
	public ItemPage<CoreItem> search(ItemQuery query)
	{
		searches++;
		List<String> ids = matches(query);
		List<CoreItem> items = new ArrayList<>();
		for (int i = query.getOffset(); i < ids.size() && i < query.getOffset() + query.getLimit(); i++)
		{
			items.add(load(CoreItem.of(query.getName()), ids.get(i)));
		}
		return new ItemPage<>(items, query, query.isWithTotal() ? Long.valueOf(ids.size()) : null);
	}

	private List<String> matches(ItemQuery query)
	{
		List<String> ids = new ArrayList<>();
		for (Map.Entry<String, Map<String, Object>> entry : data.get(query.getName()).entrySet())
		{
			if (query.getNativeQuery() != null ? matchesNative(entry.getKey(), entry.getValue(), query.getNativeQuery())
					: query.getCriteria() == null || matches(entry.getKey(), entry.getValue(), query.getCriteria()))
			{
				ids.add(entry.getKey());
			}
		}
		return ids;
	}

	private static Object value(String id, Map<String, Object> record, String attribute)
	{
		return SysAttr.ID.attribute().equals(attribute) ? id : record.get(attribute);
	}

	private static boolean matchesNative(String id, Map<String, Object> record, String query)
	{
		for (String part : query.split("\\^"))
		{
			String[] pair = part.split("=", 2);
			if (!Objects.equals(pair[1], String.valueOf(value(id, record, pair[0])))) return false;
		}
		return true;
	}

	private static boolean matches(String id, Map<String, Object> record, Criteria criteria)
	{
		switch (criteria.getOperator())
		{
			case AND:
				for (Criteria child : criteria.getChildren())
				{
					if (!matches(id, record, child)) return false;
				}
				return true;
			case EQ:
				return Objects.equals(String.valueOf(criteria.getValues().get(0)), String.valueOf(value(id, record, criteria.getAttribute())));
			case GT:
				Object value = value(id, record, criteria.getAttribute());
				return value != null && String.valueOf(value).compareTo(String.valueOf(criteria.getValues().get(0))) > 0;
			case EMPTY:
				return value(id, record, criteria.getAttribute()) == null;
			default:
				throw new NotSupportedException("memory: " + criteria);
		}
	}

	@Override
	public Stream<CoreItem> stream(ItemQuery query)
	{
		return matches(query).stream().map(id -> load(CoreItem.of(query.getName()), id)).collect(Collectors.toList()).stream();
	}

	@Override
	public long count(ItemQuery query)
	{
		return matches(query).size();
	}

	@Override
	public CoreItem create(CoreItem item)
	{
		return insert(item, String.format("%04d", ++next));
	}

	private CoreItem insert(CoreItem item, String id)
	{
		Map<String, Object> record = new TreeMap<>();
		for (Attribute attribute : item.getAttributes())
		{
			if (attribute.getValue() != null) record.put(attribute.getName(), attribute.getValue());
		}
		data.get(item.getName()).put(id, record);
		upload(item, id);
		return load(item, id);
	}

	@Override
	public CoreItem update(CoreItem item)
	{
		updates++;
		Map<String, Object> record = data.get(item.getName()).get(item.getId());
		if (record == null) throw new org.smeasy.core.api.exception.ItemNotFoundException("No " + item.getId());
		for (Attribute attribute : item.getModifiedAttributes())
		{
			if (attribute.getValue() == null) record.remove(attribute.getName());
			else record.put(attribute.getName(), attribute.getValue());
		}
		upload(item, item.getId());
		return load(item, item.getId());
	}

	@Override
	public CoreItem merge(CoreItem item, String... keyAttributes)
	{
		mergedBy = item.getCreatedBy();
		mergedOn = item.getCreatedOn();
		// on the id alone, as the classic merge of Remedy on the Request ID: the entry keeps the id of the item
		if (keyAttributes.length == 1 && (SysAttr.fromAttribute(keyAttributes[0]) == SysAttr.ID || keyAttributes[0].equals("1")))
		{
			if (item.getId() == null) throw new IllegalArgumentException("A merge on the id needs the id of the item");
			if (!data.get(item.getName()).containsKey(item.getId())) return insert(item, item.getId());

			item.setSystemFields(item.getId(), null, null, null, null, null, null);
			return update(item);
		}

		List<Criteria> keys = new ArrayList<>();
		for (String key : keyAttributes) keys.add(Criteria.eq(key, item.get(key)));
		List<String> found = matches(ItemQuery.of(item.getName()).where(Criteria.and(keys.toArray(new Criteria[0]))));
		if (found.isEmpty()) return create(item);

		item.setSystemFields(found.get(0), null, null, null, null, null, null);
		return update(item);
	}

	@Override
	public CoreItem updateIf(CoreItem item, Criteria condition)
	{
		throw new NotSupportedException("memory: updateIf");
	}

	@Override
	public void delete(String item, String id)
	{
		data.get(item).remove(id);
	}

	@Override
	public org.smeasy.core.api.SMEasy.ServerInfo info()
	{
		Map<String, String> details = new java.util.LinkedHashMap<>();
		details.put("items", String.join(",", types.keySet()));
		return new org.smeasy.core.api.SMEasy.ServerInfo("Memory", "1.0", "test", null, null, details);
	}

	@Override
	public void close()
	{
		// shared instance, nothing to release
	}

	@Override
	public String toString()
	{
		return "MemoryConnector[" + name + "]";
	}

	/**
	 * Provider of the memory connector (ServiceLoader, test class path): returns the shared instance of the name.
	 */
	public static final class Provider implements ConnectorProvider
	{
		@Override
		public String type()
		{
			return "memory";
		}

		@Override
		public Connector create(ConnectorConfig config)
		{
			MemoryConnector connector = INSTANCES.get(config.name());
			return connector != null ? connector : reset(config.name());
		}
	}
}
