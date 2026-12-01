package org.smeasy.core.api.model;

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

import org.smeasy.core.api.Connector;
import org.smeasy.core.api.exception.ConflictException;
import org.smeasy.core.api.exception.ConversionException;
import org.smeasy.core.api.query.ItemPage;
import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.core.api.query.SysAttr;
import org.smeasy.core.api.schema.AttributeDefinition;
import org.smeasy.core.api.schema.AttributeType;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Item (record) of a Service Management platform: a row of a ServiceNow table or an entry of a Remedy form.
 * <p>
 * An item has typed system fields (identifier, creation and modification details, version) and a map of
 * {@link Attribute}s. Items are created either by {@link Connector#newItem(String)} (with
 * metadata, all attributes pre-populated) or by {@link #of(String)} (lightweight, no metadata, no network).
 * <p>
 * Values are kept raw and converted lazily by the typed getters. Instances are not thread-safe.
 * <p>
 * The operations taking a {@link Connector} (<code>create, read, update, save, delete, merge, search, count</code>)
 * work on this instance and delegate to the connector: a read loads the server values into this item, a create
 * brings back the identifier and the values filled by the server, an update sends only the modified attributes.
 * Search and count use this item as an example ({@link ItemQuery#from(CoreItem)}).
 */
public class CoreItem
{
	/** Name prefix of attachments not yet saved. */
	static final String NEW_ATTACHMENT_PREFIX = "attachment:new:";

	private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

	/** ISO 8601 date/time with an offset without colon (e.g. <code>2026-11-30T10:15:00.000+0000</code>, AR REST). */
	private static final DateTimeFormatter OFFSET_DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss[.SSS]Z");

	private final String name;
	private String id;
	private Instant createdOn;
	private String createdBy;
	private Instant modifiedOn;
	private String modifiedBy;
	private Long version;
	private String actualType;
	private String displayKeyAttribute;
	private final Map<String, String> linkedKeyAttributes = new LinkedHashMap<>();
	private boolean exists;
	private final Map<String, Attribute> attributes = new LinkedHashMap<>();
	private final Map<String, AttachmentAttribute> attachments = new LinkedHashMap<>();
	private int newAttachments;

	/**
	 * Create an empty item.
	 *
	 * @param name item type name
	 */
	CoreItem(String name)
	{
		this.name = Objects.requireNonNull(name, "name");
	}

	/**
	 * Create a lightweight item, without metadata and without any network call. It contains only the
	 * attributes set by the caller.
	 *
	 * @param name item type name (table / form)
	 * @return new item
	 */
	public static CoreItem of(String name)
	{
		return new CoreItem(name);
	}

	/**
	 * Get the item type name: table name on ServiceNow, form name on Remedy or Helix.
	 *
	 * @return item type name
	 */
	public String getName()
	{
		return name;
	}

	/**
	 * Get the item identifier (<code>sys_id</code> on ServiceNow, Request ID on Remedy/Helix).
	 *
	 * @return identifier, <code>null</code> for a new item
	 */
	public String getId()
	{
		return id;
	}

	/**
	 * Set the identifier manually, e.g. to read or update an item known by its identifier. A manual identifier
	 * is only a lookup key: the item does not {@link #exists() exist} until it is read or written.
	 *
	 * @param id identifier
	 * @return this item
	 */
	public CoreItem setId(String id)
	{
		this.id = id;
		this.exists = false;

		return this;
	}

	/**
	 * Check if the item exists on the server, i.e. its identifier comes from the server (read or create).
	 * Local check, never a server call.
	 *
	 * @return <code>false</code> for a new item, an identifier set manually, or after a read that found nothing
	 *         or a delete
	 */
	public boolean exists()
	{
		return exists;
	}

	/**
	 * Get the creation time.
	 *
	 * @return creation time or <code>null</code>
	 */
	public Instant getCreatedOn()
	{
		return createdOn;
	}

	/**
	 * Get the creator (user name).
	 *
	 * @return creator or <code>null</code>
	 */
	public String getCreatedBy()
	{
		return createdBy;
	}

	/**
	 * Get the last modification time.
	 *
	 * @return modification time or <code>null</code>
	 */
	public Instant getModifiedOn()
	{
		return modifiedOn;
	}

	/**
	 * Get the last modifier (user name).
	 *
	 * @return modifier or <code>null</code>
	 */
	public String getModifiedBy()
	{
		return modifiedBy;
	}

	/**
	 * Get the version (modification counter, <code>sys_mod_count</code> on ServiceNow).
	 *
	 * @return version, <code>null</code> if not available
	 */
	public Long getVersion()
	{
		return version;
	}

	/**
	 * Get the actual item type, when the item was read through a parent type (<code>sys_class_name</code>).
	 *
	 * @return actual type or <code>null</code>
	 */
	public String getActualType()
	{
		return actualType;
	}

	/**
	 * Get the human readable key of the item, e.g. <code>INC0010001</code>: the value of the attribute chosen as
	 * display key of the item type (ServiceNow: the display field of the table; AR System: the first configured
	 * candidate field of the form). Available when the item was read with {@link ItemQuery#withKeys()} or when
	 * the connector configures keys (<code>keys.display</code>).
	 *
	 * @return display key, <code>null</code> if none
	 */
	public String getDisplayKey()
	{
		return displayKeyAttribute != null ? getRaw(displayKeyAttribute) : null;
	}

	/**
	 * Get the attribute holding the display key.
	 *
	 * @return attribute name, <code>null</code> if none
	 */
	public String getDisplayKeyAttribute()
	{
		return displayKeyAttribute;
	}

	/**
	 * Get a linked key: an identifier used to link items, e.g. <code>instance</code> (AR field 179) or
	 * <code>record</code> (AR field 379). Available as {@link #getDisplayKey()}.
	 *
	 * @param name key name
	 * @return value, <code>null</code> if there is no such key or no value
	 */
	public String getLinkedKey(String name)
	{
		String attribute = linkedKeyAttributes.get(name);
		return attribute != null ? getRaw(attribute) : null;
	}

	/**
	 * Get the linked keys of the item, by key name.
	 *
	 * @return values by key name, in the configured order
	 */
	public Map<String, String> getLinkedKeys()
	{
		Map<String, String> keys = new LinkedHashMap<>();
		for (Map.Entry<String, String> key : linkedKeyAttributes.entrySet()) keys.put(key.getKey(), getRaw(key.getValue()));
		return Collections.unmodifiableMap(keys);
	}

	/**
	 * Set the attributes holding the keys of the item. Used by connectors: the values stay ordinary attributes,
	 * the keys only point to them.
	 *
	 * @param displayAttribute attribute holding the display key, <code>null</code> for none
	 * @param linkedAttributes attribute per linked key name, <code>null</code> for none
	 */
	public void setKeys(String displayAttribute, Map<String, String> linkedAttributes)
	{
		this.displayKeyAttribute = displayAttribute;
		this.linkedKeyAttributes.clear();
		if (linkedAttributes != null) this.linkedKeyAttributes.putAll(linkedAttributes);
	}

	/**
	 * Set the value of an attribute and mark it as modified. The attribute is created if not present.
	 *
	 * @param attribute attribute name
	 * @param value     new value
	 * @return this item
	 */
	public CoreItem set(String attribute, Object value)
	{
		attributes.computeIfAbsent(Objects.requireNonNull(attribute, "attribute"), key -> new Attribute(key, null)).setValue(value);

		return this;
	}

	/**
	 * Get an attribute.
	 *
	 * @param attribute attribute name
	 * @return the attribute, <code>null</code> if not present
	 */
	public Attribute getAttribute(String attribute)
	{
		return attributes.get(attribute);
	}

	/**
	 * Get the value of an attribute, as loaded (raw) or as set.
	 *
	 * @param attribute attribute name
	 * @return value, <code>null</code> if empty or not present
	 */
	public Object get(String attribute)
	{
		Attribute value = attributes.get(attribute);
		return value != null ? value.getValue() : null;
	}

	/**
	 * Get the raw (string) value of an attribute.
	 *
	 * @param attribute attribute name
	 * @return raw value, <code>null</code> if empty or not present
	 */
	public String getRaw(String attribute)
	{
		return raw(get(attribute));
	}

	/**
	 * Get the value of an attribute converted to the requested type.
	 *
	 * @param attribute attribute name
	 * @param type      requested Java type
	 * @param <T>       requested type
	 * @return converted value, <code>null</code> if empty or not present
	 * @throws ConversionException if the value cannot be converted
	 */
	public <T> T get(String attribute, Class<T> type)
	{
		return convert(get(attribute), type, attribute);
	}

	/**
	 * Get the value of an attribute as {@link Long}.
	 *
	 * @param attribute attribute name
	 * @return value, <code>null</code> if empty or not present
	 */
	public Long getLong(String attribute)
	{
		return get(attribute, Long.class);
	}

	/**
	 * Get the value of an attribute as {@link BigDecimal}.
	 *
	 * @param attribute attribute name
	 * @return value, <code>null</code> if empty or not present
	 */
	public BigDecimal getDecimal(String attribute)
	{
		return get(attribute, BigDecimal.class);
	}

	/**
	 * Get the value of an attribute as {@link Boolean}.
	 *
	 * @param attribute attribute name
	 * @return value, <code>null</code> if empty or not present
	 */
	public Boolean getBoolean(String attribute)
	{
		return get(attribute, Boolean.class);
	}

	/**
	 * Get the value of an attribute as {@link Instant} (UTC).
	 *
	 * @param attribute attribute name
	 * @return value, <code>null</code> if empty or not present
	 */
	public Instant getInstant(String attribute)
	{
		return get(attribute, Instant.class);
	}

	/**
	 * Get the value of an attribute as {@link LocalDate}.
	 *
	 * @param attribute attribute name
	 * @return value, <code>null</code> if empty or not present
	 */
	public LocalDate getDate(String attribute)
	{
		return get(attribute, LocalDate.class);
	}

	/**
	 * Get the value of an attribute as {@link LocalTime}.
	 *
	 * @param attribute attribute name
	 * @return value, <code>null</code> if empty or not present
	 */
	public LocalTime getTime(String attribute)
	{
		return get(attribute, LocalTime.class);
	}

	/**
	 * Get the value of an attribute as {@link Duration}.
	 *
	 * @param attribute attribute name
	 * @return value, <code>null</code> if empty or not present
	 */
	public Duration getDuration(String attribute)
	{
		return get(attribute, Duration.class);
	}

	/**
	 * Get the value of a currency attribute. The currency code is known only when display values were loaded.
	 *
	 * @param attribute attribute name
	 * @return value, <code>null</code> if empty or not present
	 */
	public Currency getCurrency(String attribute)
	{
		return get(attribute, Currency.class);
	}

	/**
	 * Get the value of an attribute as a list of strings (e.g. a ServiceNow <code>glide_list</code>).
	 *
	 * @param attribute attribute name
	 * @return value, empty list if empty, <code>null</code> if not present
	 */
	@SuppressWarnings("unchecked")
	public List<String> getList(String attribute)
	{
		if (!attributes.containsKey(attribute)) return null;

		List<String> list = get(attribute, List.class);
		return list != null ? list : Collections.<String>emptyList();
	}

	/**
	 * Get the label of the current value, for attributes having a list of options. When the option is not
	 * known, the display value loaded from the server is returned.
	 *
	 * @param attribute attribute name
	 * @return label, <code>null</code> if not available
	 */
	public String getLabel(String attribute)
	{
		Attribute value = attributes.get(attribute);
		if (value == null) return null;

		AttributeDefinition.EnumSpec options = value.getOptions();
		AttributeDefinition.EnumOption option = options != null ? options.find(value.getValue()) : null;
		if (option != null && option.label() != null) return option.label();

		return value.getDisplayValue();
	}

	/**
	 * Get all attributes (without attachments), in loading order.
	 *
	 * @return unmodifiable view of the attributes
	 */
	public Collection<Attribute> getAttributes()
	{
		return Collections.unmodifiableCollection(attributes.values());
	}

	/**
	 * Get the attributes modified by the caller.
	 *
	 * @return modified attributes
	 */
	public List<Attribute> getModifiedAttributes()
	{
		List<Attribute> modified = new ArrayList<>();
		attributes.values().stream().filter(Attribute::isModified).forEach(modified::add);

		return modified;
	}

	/**
	 * Get the attachments of the item, without the removed ones.
	 *
	 * @return attachments
	 */
	public Collection<AttachmentAttribute> getAttachments()
	{
		List<AttachmentAttribute> visible = new ArrayList<>();
		for (AttachmentAttribute attachment : attachments.values())
		{
			if (!attachment.isRemoved()) visible.add(attachment);
		}

		return visible;
	}

	/**
	 * Add a new attachment. It is uploaded by the next create or update.
	 *
	 * @param fileName file name
	 * @param content  content; its content type is guessed from the file name when missing
	 * @return the new attachment attribute
	 */
	public AttachmentAttribute addAttachment(String fileName, AttachmentContent content)
	{
		Objects.requireNonNull(fileName, "fileName");
		Objects.requireNonNull(content, "content");

		String key = NEW_ATTACHMENT_PREFIX + (++newAttachments);
		String contentType = content.contentType() != null ? content.contentType() : AttachmentContent.guessContentType(fileName);

		AttachmentAttribute attachment = new AttachmentAttribute(key, AttributeDefinition.of(key, AttributeType.ATTACHMENT),
				null, fileName, contentType, content.length(), null, null, content);
		attachment.setValue(fileName);
		attachments.put(key, attachment);

		return attachment;
	}

	/**
	 * Remove an attachment. A new attachment is simply discarded; an existing one is deleted by the next update.
	 *
	 * @param attachment attachment of this item
	 * @throws IllegalArgumentException if the attachment does not belong to this item
	 */
	public void removeAttachment(AttachmentAttribute attachment)
	{
		Objects.requireNonNull(attachment, "attachment");
		if (attachments.get(attachment.getName()) != attachment) throw new IllegalArgumentException("Attachment '" + attachment.getName() + "' does not belong to this item");

		if (attachment.isNew()) attachments.remove(attachment.getName());
			else attachment.markRemoved();
	}

	/**
	 * Create this item on the server ({@link Connector#create(CoreItem)}): every attribute having a value is sent;
	 * the identifier and the values filled by the server are loaded into this item.
	 *
	 * @param connector connector
	 * @return this item
	 */
	public CoreItem create(Connector connector)
	{
		return connector.create(this);
	}

	/**
	 * Read this item from the server into this instance: by identifier when it has one, else by example (the
	 * modified attributes are the criteria). The attributes read are loaded and their modified flags cleared
	 * (server values win); the other attributes are left untouched. When nothing is found the item is unchanged
	 * and {@link #exists()} stays <code>false</code>.
	 *
	 * @param connector connector
	 * @return this item
	 * @throws ConflictException     if more than one item matches the example
	 * @throws IllegalStateException if the item has neither an identifier nor a modified attribute
	 */
	public CoreItem read(Connector connector)
	{
		if (id != null)
		{
			CoreItem found = connector.read(name, id);
			if (found != null) load(found);

			return this;
		}

		return readUnique(connector, ItemQuery.from(this), "the example " + getModifiedAttributes());
	}

	/**
	 * Read into this instance the single item of this type matching a native query of the platform (e.g. a
	 * ServiceNow encoded query). Only the name of this item is used: its identifier and values are ignored. When
	 * nothing is found the item is unchanged.
	 *
	 * @param connector connector
	 * @param query     query in the native language of the platform
	 * @return this item
	 * @throws ConflictException if more than one item matches the query
	 */
	public CoreItem read(Connector connector, String query)
	{
		return readUnique(connector, ItemQuery.nativeQuery(name, query), "the query '" + query + "'");
	}

	/**
	 * Read into this instance the first item matching the example, ordered by creation time (oldest first).
	 *
	 * @param connector connector
	 * @return this item
	 * @see #read(Connector)
	 */
	public CoreItem readFirst(Connector connector)
	{
		return readFirst(connector, ItemQuery.Sort.asc(SysAttr.CREATED_ON.attribute()));
	}

	/**
	 * Read into this instance the first item matching the example, in the given order.
	 *
	 * @param connector connector
	 * @param sort      order of the matching items
	 * @return this item
	 * @see #read(Connector)
	 */
	public CoreItem readFirst(Connector connector, ItemQuery.Sort sort)
	{
		if (id != null) return read(connector);
		return readFirst(connector, ItemQuery.from(this).orderBy(sort));
	}

	/**
	 * Read into this instance the first item of this type matching a native query of the platform. The order is
	 * the one given in the query, completed by creation time (oldest first). Only the name of this item is used:
	 * its identifier and values are ignored. When nothing is found the item is unchanged.
	 *
	 * @param connector connector
	 * @param query     query in the native language of the platform
	 * @return this item
	 */
	public CoreItem readFirst(Connector connector, String query)
	{
		return readFirst(connector, ItemQuery.nativeQuery(name, query).orderBy(SysAttr.CREATED_ON.attribute()));
	}

	/**
	 * Update this item on the server ({@link Connector#update(CoreItem)}): only the modified attributes are sent.
	 *
	 * @param connector connector
	 * @return this item
	 * @throws IllegalStateException if the item has no identifier
	 */
	public CoreItem update(Connector connector)
	{
		return connector.update(this);
	}

	/**
	 * Create this item if it has no identifier, else update it ({@link Connector#save(CoreItem)}).
	 *
	 * @param connector connector
	 * @return this item
	 */
	public CoreItem save(Connector connector)
	{
		return connector.save(this);
	}

	/**
	 * Upsert this item by business keys ({@link Connector#merge(CoreItem, String...)}).
	 *
	 * @param connector     connector
	 * @param keyAttributes names of the key attributes
	 * @return this item
	 * @throws ConflictException if more than one item matches the keys
	 */
	public CoreItem merge(Connector connector, String... keyAttributes)
	{
		return connector.merge(this, keyAttributes);
	}

	/**
	 * Delete this item on the server ({@link Connector#delete(CoreItem)}). The item then no longer exists: its
	 * identifier and system fields are cleared, its attribute values are kept.
	 *
	 * @param connector connector
	 * @throws IllegalStateException if the item does not exist
	 */
	public void delete(Connector connector)
	{
		connector.delete(this);
	}

	/**
	 * Search the items matching this item used as an example (first page).
	 *
	 * @param connector connector
	 * @return page of new items, empty if nothing matches
	 * @throws IllegalStateException if this item has an identifier or no modified attribute
	 */
	public ItemPage<CoreItem> search(Connector connector)
	{
		return connector.search(ItemQuery.from(this));
	}

	/**
	 * Count the items matching this item used as an example.
	 *
	 * @param connector connector
	 * @return number of matching items
	 * @throws IllegalStateException if this item has an identifier or no modified attribute
	 */
	public long count(Connector connector)
	{
		return connector.count(ItemQuery.from(this));
	}

	/**
	 * Search the items of this type matching a native query of the platform (first page). Only the name of this
	 * item is used: its identifier and values are ignored.
	 *
	 * @param connector connector
	 * @param query     query in the native language of the platform
	 * @return page of new items, empty if nothing matches
	 */
	public ItemPage<CoreItem> search(Connector connector, String query)
	{
		return connector.search(ItemQuery.nativeQuery(name, query));
	}

	/**
	 * Count the items of this type matching a native query of the platform. Only the name of this item is used.
	 *
	 * @param connector connector
	 * @param query     query in the native language of the platform
	 * @return number of matching items
	 */
	public long count(Connector connector, String query)
	{
		return connector.count(ItemQuery.nativeQuery(name, query));
	}

	/**
	 * Get a textual representation of the item.
	 *
	 * @return item type, identifier and attributes
	 */
	@Override
	public String toString()
	{
		return "CoreItem[" + name + (id != null ? ":" + id : "") + "]" + attributes.values();
	}

	/**
	 * Set the system fields, as read from the server. Used by connectors: the item {@link #exists()} when the
	 * identifier is not <code>null</code>.
	 *
	 * @param id         identifier
	 * @param createdOn  creation time
	 * @param createdBy  creator
	 * @param modifiedOn modification time
	 * @param modifiedBy modifier
	 * @param version    version (modification counter)
	 * @param actualType actual item type
	 */
	public void setSystemFields(String id, Instant createdOn, String createdBy, Instant modifiedOn, String modifiedBy,
						 Long version, String actualType)
	{
		this.id = id;
		this.createdOn = createdOn;
		this.createdBy = createdBy;
		this.modifiedOn = modifiedOn;
		this.modifiedBy = modifiedBy;
		this.version = version;
		this.actualType = actualType;
		this.exists = id != null;
	}

	private CoreItem readUnique(Connector connector, ItemQuery query, String matching)
	{
		List<CoreItem> found = connector.search(query.limit(2)).items();
		if (found.size() > 1) throw new ConflictException("More than one '" + name + "' item matches " + matching);
		if (found.size() == 1) load(found.get(0));

		return this;
	}

	private CoreItem readFirst(Connector connector, ItemQuery query)
	{
		List<CoreItem> found = connector.search(query.limit(1)).items();
		if (!found.isEmpty()) load(found.get(0));

		return this;
	}

	/**
	 * Load into this item the server state of another instance of the same item: system fields, the attributes it
	 * holds (flags cleared) and its attachments.
	 *
	 * @param source item read from the server
	 */
	private void load(CoreItem source)
	{
		setSystemFields(source.id, source.createdOn, source.createdBy, source.modifiedOn, source.modifiedBy,
				source.version, source.actualType);
		setKeys(source.displayKeyAttribute, source.linkedKeyAttributes);

		for (Attribute attribute : source.attributes.values())
		{
			Attribute target = attributes.get(attribute.getName());
			if (target == null || target.getDefinition() == null && attribute.getDefinition() != null)
			{
				attributes.put(attribute.getName(), attribute);
			}
			else
			{
				target.load(attribute.getValue(), attribute.getDisplayValue());
				target.markClean();
			}
		}

		source.attachments.values().forEach(this::setAttachment);
	}

	/**
	 * Add an attribute, replacing any attribute with the same name. Used by connectors to add loaded attributes.
	 *
	 * @param attribute attribute
	 */
	public void setAttribute(Attribute attribute)
	{
		attributes.put(attribute.getName(), attribute);
	}

	/**
	 * Add an attachment, replacing any attachment with the same name. Used by connectors to add stored attachments.
	 *
	 * @param attachment attachment
	 */
	public void setAttachment(AttachmentAttribute attachment)
	{
		attachments.put(attachment.getName(), attachment);
	}

	/**
	 * Remove an attachment from this item only, without deleting it on the server. Used by connectors.
	 *
	 * @param name attachment attribute name
	 * @return the removed attachment, <code>null</code> if not present
	 */
	public AttachmentAttribute dropAttachment(String name)
	{
		return attachments.remove(name);
	}

	/**
	 * Get all attachments, including the new ones and those marked as removed. Used by connectors.
	 *
	 * @return unmodifiable view of all attachments
	 */
	public Collection<AttachmentAttribute> getAllAttachments()
	{
		return Collections.unmodifiableCollection(attachments.values());
	}

	/**
	 * Clear the modified flags after a successful write and forget the removed attachments. Used by connectors.
	 */
	public void markClean()
	{
		attributes.values().forEach(Attribute::markClean);
		attachments.values().removeIf(AttachmentAttribute::isRemoved);
		attachments.values().forEach(Attribute::markClean);
	}

	/**
	 * Get the raw (string) form of a value.
	 *
	 * @param value value
	 * @return raw form, <code>null</code> for <code>null</code>
	 */
	private static String raw(Object value)
	{
		if (value == null) return null;
		if (value instanceof String) return (String) value;
		if (value instanceof BigDecimal) return ((BigDecimal) value).toPlainString();
		if (value instanceof Currency) return ((Currency) value).amount() != null ? ((Currency) value).amount().toPlainString() : null;
		if (value instanceof Collection)
		{
			List<String> parts = new ArrayList<>();
			for (Object element : (Collection<?>) value) parts.add(raw(element));

			return String.join(",", parts);
		}

		return value.toString();
	}

	/**
	 * Convert a value to the requested Java type.
	 *
	 * @param value     value to convert
	 * @param type      requested type
	 * @param attribute attribute name, for error reporting
	 * @param <T>       requested type
	 * @return converted value, <code>null</code> for <code>null</code> or empty values
	 * @throws ConversionException if the value cannot be converted
	 */
	@SuppressWarnings("unchecked")
	private static <T> T convert(Object value, Class<T> type, String attribute)
	{
		if (value == null) return null;
		if ("".equals(value)) return null;
		if (type.isInstance(value)) return type.cast(value);

		try
		{
			Object result;

			if (type == String.class) result = raw(value);
			else if (type == Long.class) result = toLong(value);
			else if (type == Integer.class) result = Math.toIntExact(toLong(value));
			else if (type == BigDecimal.class) result = toDecimal(value);
			else if (type == Boolean.class) result = toBoolean(value);
			else if (type == Instant.class) result = toInstant(value);
			else if (type == LocalDate.class) result = toDate(value);
			else if (type == LocalTime.class) result = toTime(value);
			else if (type == Duration.class) result = toDuration(value);
			else if (type == Currency.class) result = new Currency(toDecimal(value), null);
			else if (type == List.class) result = toList(value);
			else result = null;

			if (result == null) throw failure(value, type, attribute, null);

			return (T) result;
		}
		catch (ConversionException e)
		{
			throw e;
		}
		catch (RuntimeException e)
		{
			throw failure(value, type, attribute, e);
		}
	}

	private static ConversionException failure(Object value, Class<?> type, String attribute, Throwable cause)
	{
		return new ConversionException("Cannot convert value of attribute '" + attribute + "' to " + type.getSimpleName(),
				attribute, type, raw(value), cause);
	}

	private static Long toLong(Object value)
	{
		if (value instanceof BigDecimal) return ((BigDecimal) value).longValueExact();
		if (value instanceof Number) return ((Number) value).longValue();

		return Long.parseLong(raw(value).trim());
	}

	private static BigDecimal toDecimal(Object value)
	{
		if (value instanceof Currency) return ((Currency) value).amount();

		return new BigDecimal(raw(value).trim());
	}

	private static Boolean toBoolean(Object value)
	{
		if (value instanceof Number) return ((Number) value).intValue() != 0;

		String text = raw(value).trim();

		if (text.equalsIgnoreCase("true") || text.equals("1")) return Boolean.TRUE;
		if (text.equalsIgnoreCase("false") || text.equals("0")) return Boolean.FALSE;

		throw new IllegalArgumentException("Not a boolean: " + text);
	}

	private static Instant toInstant(Object value)
	{
		if (value instanceof Number) return Instant.ofEpochSecond(((Number) value).longValue());
		if (value instanceof LocalDateTime) return ((LocalDateTime) value).toInstant(ZoneOffset.UTC);

		String text = raw(value).trim();

		if (isDigits(text)) return Instant.ofEpochSecond(Long.parseLong(text));

		try
		{
			return Instant.parse(text);
		}
		catch (DateTimeParseException e)
		{
			if (text.indexOf('T') > 0) return OFFSET_DATE_TIME.parse(text, Instant::from);
			return LocalDateTime.parse(text, DATE_TIME).toInstant(ZoneOffset.UTC);
		}
	}

	private static LocalDate toDate(Object value)
	{
		if (value instanceof Instant) return ((Instant) value).atOffset(ZoneOffset.UTC).toLocalDate();

		String text = raw(value).trim();
		return LocalDate.parse(text.length() > 10 ? text.substring(0, 10) : text);
	}

	private static LocalTime toTime(Object value)
	{
		String text = raw(value).trim();
		int space = text.indexOf(' ');

		return LocalTime.parse(space >= 0 ? text.substring(space + 1) : text);
	}

	private static Duration toDuration(Object value)
	{
		if (value instanceof Number) return Duration.ofSeconds(((Number) value).longValue());

		String text = raw(value).trim();

		if (text.startsWith("P") || text.startsWith("-P")) return Duration.parse(text);
		if (isDigits(text)) return Duration.ofSeconds(Long.parseLong(text));

		return Duration.ofSeconds(LocalDateTime.parse(text, DATE_TIME).toEpochSecond(ZoneOffset.UTC));
	}

	private static List<String> toList(Object value)
	{
		List<String> list = new ArrayList<>();

		if (value instanceof Collection)
		{
			for (Object element : (Collection<?>) value) list.add(raw(element));
		}
		else
		{
			for (String part : raw(value).split(","))
			{
				if (!part.trim().isEmpty()) list.add(part.trim());
			}
		}

		return Collections.unmodifiableList(list);
	}

	private static boolean isDigits(String text)
	{
		if (text.isEmpty()) return false;
		for (int i = 0; i < text.length(); i++)
		{
			if (!Character.isDigit(text.charAt(i))) return false;
		}

		return true;
	}
}
