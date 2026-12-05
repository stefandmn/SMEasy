package org.smeasy.remedy.impl;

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

import com.bmc.arsys.api.AttachmentValue;
import com.bmc.arsys.api.Constants;
import com.bmc.arsys.api.CurrencyValue;
import com.bmc.arsys.api.DataType;
import com.bmc.arsys.api.DateInfo;
import com.bmc.arsys.api.DiaryItem;
import com.bmc.arsys.api.DiaryListValue;
import com.bmc.arsys.api.Entry;
import com.bmc.arsys.api.Time;
import com.bmc.arsys.api.Timestamp;
import com.bmc.arsys.api.Value;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.smeasy.core.api.exception.ConversionException;
import org.smeasy.core.api.model.AttachmentAttribute;
import org.smeasy.core.api.model.AttachmentContent;
import org.smeasy.core.api.model.Attribute;
import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.model.Currency;
import org.smeasy.core.api.schema.AttributeDefinition;
import org.smeasy.core.api.schema.AttributeType;
import org.smeasy.core.http.Json;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.JulianFields;
import java.util.List;
import java.util.Map;

/**
 * Converts between AR values ({@link Value}, keyed by field id in an {@link Entry}) and item values.
 * <ul>
 * 	<li>character fields: {@link String}; selection fields: the selection name (the number when the form has no
 * 	such selection), as with the <code>helix</code> adapter; written from a name or a number;</li>
 * 	<li>integer and bitmask: {@link Integer}; real: {@link Double}; decimal: {@link BigDecimal};
 * 	currency: {@link Currency};</li>
 * 	<li>date/time: {@link Instant} (AR timestamp, epoch seconds); date: {@link LocalDate} (AR Julian day);
 * 	time of day: {@link LocalTime} (AR seconds since midnight);</li>
 * 	<li>diary: JSON text <code>[{"timestamp":"...","user":"...","text":"..."}]</code>; written as text appended to
 * 	the diary;</li>
 * 	<li>attachment fields: {@link AttachmentAttribute}s named by the field, with lazy content.</li>
 * </ul>
 */
public final class RemedyValues
{
	private RemedyValues()
	{
        //nothing here
	}

	/**
	 * Load an entry into an item: system fields, attributes and, when asked, attachments.
	 *
	 * @param item        item
	 * @param id          entry id
	 * @param entry       entry
	 * @param form        form description
	 * @param attachments reader of attachment content, <code>null</code> to skip attachments
	 */
	public static void load(CoreItem item, String id, Entry entry, RemedyFormLoader.FormInfo form, Blobs attachments)
	{
		item.setSystemFields(id,
				instant(entry.get(RemedyFormLoader.CREATE_DATE)),
				text(entry.get(RemedyFormLoader.SUBMITTER)),
				instant(entry.get(RemedyFormLoader.MODIFIED_DATE)),
				text(entry.get(RemedyFormLoader.LAST_MODIFIED_BY)),
				null, null);

		for (Map.Entry<Integer, Value> value : entry.entrySet())
		{
			int fieldId = value.getKey();
			String name = form.name(fieldId);

            if (name == null || RemedyFormLoader.FormInfo.isSystem(fieldId)) continue;

			AttributeDefinition definition = form.type().attribute(name);
			if (form.attachmentFields().contains(fieldId))
			{
				item.dropAttachment(name);
				Object content = value.getValue() != null ? value.getValue().getValue() : null;

                if (attachments != null && content instanceof AttachmentValue)
				{
					item.setAttachment(attachment(item.getName(), id, fieldId, name, definition, (AttachmentValue) content, attachments));
				}

				continue;
			}

			Attribute attribute = item.getAttribute(name);
			if (attribute == null)
			{
				attribute = new Attribute(name, definition);
				item.setAttribute(attribute);
			}

			attribute.load(java(value.getValue(), form, fieldId), null);
		}

		item.markClean();
	}

	/**
	 * Convert an AR value to an item value.
	 *
	 * @param value   AR value, may be <code>null</code>
	 * @param form    form description
	 * @param fieldId field id
	 * @return item value, <code>null</code> for an empty value
	 */
	public static Object java(Value value, RemedyFormLoader.FormInfo form, int fieldId)
	{
		Object raw = value != null ? value.getValue() : null;
		if (raw == null) return null;

		if (raw instanceof Timestamp) return Instant.ofEpochSecond(((Timestamp) raw).getValue());
		if (raw instanceof DateInfo) return LocalDate.MIN.with(JulianFields.JULIAN_DAY, ((DateInfo) raw).getValue());
		if (raw instanceof Time) return LocalTime.ofSecondOfDay(((Time) raw).getValue());
		if (raw instanceof CurrencyValue)
		{
			CurrencyValue currency = (CurrencyValue) raw;
			return currency.getValue() != null ? new Currency(currency.getValue(), currency.getCurrencyCode()) : null;
		}
		if (raw instanceof DiaryListValue) return diary((DiaryListValue) raw);
		if (raw instanceof AttachmentValue) return ((AttachmentValue) raw).getName();
		if (raw instanceof Integer && form.dataType(fieldId) == Constants.AR_DATA_TYPE_ENUM)
		{
			AttributeDefinition.EnumOption option = option(form, fieldId, (Integer) raw);
			return option != null ? option.label() : raw;
		}

		return raw;
	}

	/**
	 * Build the entry of a write.
	 *
	 * @param attributes attributes to write
	 * @param form       form description
	 * @return entry keyed by field id
	 * @throws ConversionException if a value cannot be written to its field
	 */
	public static Entry entry(List<Attribute> attributes, RemedyFormLoader.FormInfo form)
	{
		Entry entry = new Entry();
		for (Attribute attribute : attributes)
		{
			Integer id = form.id(attribute.getName());

			if (id == null) throw new ConversionException("Form '" + form.type().name() + "' has no field '" + attribute.getName() + "'", attribute.getName(), Object.class, String.valueOf(attribute.getValue()), null);

			entry.put(id, value(attribute.getName(), attribute.getValue(), form, id));
		}

		return entry;
	}

	/**
	 * Convert an item value to an AR value, following the data type of the field.
	 *
	 * @param name    attribute name, for error messages
	 * @param value   item value
	 * @param form    form description
	 * @param fieldId field id
	 * @return AR value
	 * @throws ConversionException if the value cannot be written to the field
	 */
	public static Value value(String name, Object value, RemedyFormLoader.FormInfo form, int fieldId)
	{
		if (value == null || "".equals(value)) return new Value();

		try
		{
			switch (form.dataType(fieldId))
			{
				case Constants.AR_DATA_TYPE_CHAR:
				case Constants.AR_DATA_TYPE_DIARY:
					return new Value(text(value));
				case Constants.AR_DATA_TYPE_ENUM:
					return new Value(selection(value, form, fieldId), DataType.ENUM);
				case Constants.AR_DATA_TYPE_INTEGER:
					return new Value(Math.toIntExact(integer(value)));
				case Constants.AR_DATA_TYPE_BITMASK:
					return new Value(Math.toIntExact(integer(value)), DataType.BITMASK);
				case Constants.AR_DATA_TYPE_REAL:
					return new Value(decimal(value).doubleValue());
				case Constants.AR_DATA_TYPE_DECIMAL:
					return new Value(decimal(value));
				case Constants.AR_DATA_TYPE_TIME:
					return new Value(new Timestamp(instant(value).getEpochSecond()));
				case Constants.AR_DATA_TYPE_DATE:
					LocalDate date = value instanceof LocalDate ? (LocalDate) value : LocalDate.parse(text(value).trim());
					return new Value(new DateInfo((int) date.getLong(JulianFields.JULIAN_DAY)));
				case Constants.AR_DATA_TYPE_TIME_OF_DAY:
					LocalTime time = value instanceof LocalTime ? (LocalTime) value : LocalTime.parse(text(value).trim());
					return new Value(new Time(time.toSecondOfDay()));
				case Constants.AR_DATA_TYPE_CURRENCY:
					Currency currency = value instanceof Currency ? (Currency) value : new Currency(decimal(value), null);
					return new Value(new CurrencyValue(currency.amount(), currency.code(), null, null));
				default:
					throw new IllegalArgumentException("unsupported data type " + form.dataType(fieldId));
			}
		}
		catch (ConversionException e)
		{
			throw e;
		}
		catch (RuntimeException e)
		{
			throw new ConversionException("Value of type " + value.getClass().getName() + " cannot be written to field '" + name + "'",
					name, value.getClass(), String.valueOf(value), e);
		}
	}

	/**
	 * Get the attachment value of a new attachment.
	 *
	 * @param attachment new attachment
	 * @return AR value with the content
	 */
	public static Value attachment(AttachmentAttribute attachment)
	{
		try (InputStream in = attachment.getContent().openStream())
		{
			return new Value(new AttachmentValue(attachment.getFileName(), in.readAllBytes()));
		}
		catch (IOException e)
		{
			throw new UncheckedIOException("Cannot read attachment '" + attachment.getFileName() + "'", e);
		}
	}

	private static AttachmentAttribute attachment(String form, String id, int fieldId, String name, AttributeDefinition definition,
												  AttachmentValue value, Blobs blobs)
	{
		String type = AttachmentContent.guessContentType(String.valueOf(value.getName()));
		long size = value.getOriginalSize();

		AttachmentContent content = new AttachmentContent()
		{
			@Override
			public InputStream openStream()
			{
				return new ByteArrayInputStream(blobs.read(form, id, fieldId));
			}

			@Override
			public long length()
			{
				return size;
			}

			@Override
			public String contentType()
			{
				return type;
			}

			@Override
			public boolean isRepeatable()
			{
				return true;
			}
		};

		return new AttachmentAttribute(name, definition != null ? definition : AttributeDefinition.of(name, AttributeType.ATTACHMENT),
				name, value.getName(), type, size, null, null, content);
	}

	private static AttributeDefinition.EnumOption option(RemedyFormLoader.FormInfo form, int fieldId, int number)
	{
		AttributeDefinition definition = form.type().attribute(form.name(fieldId));
		if (definition == null || definition.options() == null) return null;

		for (AttributeDefinition.EnumOption option : definition.options().options())
		{
			if (option.order() == number) return option;
		}
		return null;
	}

	private static Integer selection(Object value, RemedyFormLoader.FormInfo form, int fieldId)
	{
		if (value instanceof Number) return ((Number) value).intValue();

		String text = text(value).trim();
		AttributeDefinition definition = form.type().attribute(form.name(fieldId));
		if (definition != null && definition.options() != null)
		{
			for (AttributeDefinition.EnumOption option : definition.options().options())
			{
				if (text.equals(option.label()) || text.equals(String.valueOf(option.storedValue()))) return option.order();
			}
		}

		if (!text.isEmpty() && text.chars().allMatch(Character::isDigit)) return Integer.valueOf(text);
		throw new IllegalArgumentException("no selection '" + text + "'");
	}

	private static long integer(Object value)
	{
		if (value instanceof Boolean) return ((Boolean) value) ? 1 : 0;
		if (value instanceof Duration) return ((Duration) value).getSeconds();
		if (value instanceof BigDecimal) return ((BigDecimal) value).longValueExact();
		if (value instanceof Number) return ((Number) value).longValue();
		return Long.parseLong(text(value).trim());
	}

	private static BigDecimal decimal(Object value)
	{
		if (value instanceof BigDecimal) return (BigDecimal) value;
		if (value instanceof Currency) return ((Currency) value).amount();
		return new BigDecimal(text(value).trim());
	}

	private static Instant instant(Object value)
	{
		if (value instanceof Instant) return (Instant) value;
		if (value instanceof Number) return Instant.ofEpochSecond(((Number) value).longValue());

		String text = text(value).trim();
		if (!text.isEmpty() && text.chars().allMatch(Character::isDigit)) return Instant.ofEpochSecond(Long.parseLong(text));
		return Instant.parse(text);
	}

	private static String text(Object value)
	{
		if (value instanceof List) return String.join(";", ((List<?>) value).stream().map(String::valueOf).toArray(String[]::new));
		return String.valueOf(value);
	}

	private static Instant instant(Value value)
	{
		Object raw = value != null ? value.getValue() : null;
		return raw instanceof Timestamp ? Instant.ofEpochSecond(((Timestamp) raw).getValue()) : null;
	}

	private static String text(Value value)
	{
		Object raw = value != null ? value.getValue() : null;
		return raw != null ? String.valueOf(raw) : null;
	}

	private static String diary(DiaryListValue diary)
	{
		ArrayNode items = JsonNodeFactory.instance.arrayNode();
		for (DiaryItem entry : diary)
		{
			ObjectNode item = items.addObject();
			item.put("timestamp", entry.getTimestamp() != null ? Instant.ofEpochSecond(entry.getTimestamp().getValue()).toString() : null);
			item.put("user", entry.getUser());
			item.put("text", entry.getText());
		}

		return new String(Json.write(items), StandardCharsets.UTF_8);
	}

	/**
	 * Reader of the content of stored attachments.
	 */
	@FunctionalInterface
	public interface Blobs
	{
		/**
		 * Read the content of an attachment field.
		 *
		 * @param form    form name
		 * @param id      entry id
		 * @param fieldId attachment field id
		 * @return content
		 */
		byte[] read(String form, String id, int fieldId);
	}
}
