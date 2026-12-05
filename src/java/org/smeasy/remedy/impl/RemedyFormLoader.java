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

import com.bmc.arsys.api.CharacterFieldLimit;
import com.bmc.arsys.api.Constants;
import com.bmc.arsys.api.EnumItem;
import com.bmc.arsys.api.Field;
import com.bmc.arsys.api.FieldLimit;
import com.bmc.arsys.api.SelectionFieldLimit;
import org.smeasy.core.api.schema.AttributeDefinition.EnumMode;
import org.smeasy.core.api.schema.AttributeDefinition.EnumOption;
import org.smeasy.core.api.schema.AttributeDefinition.EnumSpec;
import org.smeasy.core.api.schema.AttributeDefinition;
import org.smeasy.core.api.schema.AttributeType;
import org.smeasy.core.api.schema.ItemType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the description of a form from its data fields (AR Java API <code>getListFieldObjects</code>): the data
 * fields become attribute definitions named by their field name; the core fields (1 Request ID, 2 Submitter,
 * 3 Create Date, 5 Last Modified By, 6 Modified Date) give the system fields of the items. Selection options keep
 * the selection name as stored value and the enum number as order, like the <code>helix</code> adapter.
 */
public final class RemedyFormLoader
{
	/** Core field: entry id. */
	public static final int REQUEST_ID = 1;

	/** Core field: submitter. */
	public static final int SUBMITTER = 2;

	/** Core field: create date. */
	public static final int CREATE_DATE = 3;

	/** Core field: last modified by. */
	public static final int LAST_MODIFIED_BY = 5;

	/** Core field: modified date. */
	public static final int MODIFIED_DATE = 6;

	/** Core fields holding the system fields of the items. */
	public static final int[] SYSTEM_IDS = { REQUEST_ID, SUBMITTER, CREATE_DATE, LAST_MODIFIED_BY, MODIFIED_DATE };

	private static final Map<Integer, String> DATA_TYPES = new HashMap<>();
	private static final Map<Integer, AttributeType> TYPES = new HashMap<>();

	static
	{
		type(Constants.AR_DATA_TYPE_CHAR, "CHAR", AttributeType.TEXT);
		type(Constants.AR_DATA_TYPE_DIARY, "DIARY", AttributeType.JOURNAL);
		type(Constants.AR_DATA_TYPE_ENUM, "ENUM", AttributeType.TEXT);
		type(Constants.AR_DATA_TYPE_INTEGER, "INTEGER", AttributeType.INTEGER);
		type(Constants.AR_DATA_TYPE_BITMASK, "BITMASK", AttributeType.INTEGER);
		type(Constants.AR_DATA_TYPE_REAL, "REAL", AttributeType.DECIMAL);
		type(Constants.AR_DATA_TYPE_DECIMAL, "DECIMAL", AttributeType.DECIMAL);
		type(Constants.AR_DATA_TYPE_TIME, "TIME", AttributeType.DATETIME);
		type(Constants.AR_DATA_TYPE_DATE, "DATE", AttributeType.DATE);
		type(Constants.AR_DATA_TYPE_TIME_OF_DAY, "TIME_OF_DAY", AttributeType.TIME);
		type(Constants.AR_DATA_TYPE_CURRENCY, "CURRENCY", AttributeType.CURRENCY);
		type(Constants.AR_DATA_TYPE_ATTACH, "ATTACHMENT", AttributeType.ATTACHMENT);
	}

	private static void type(int dataType, String name, AttributeType type)
	{
		DATA_TYPES.put(dataType, name);
		TYPES.put(dataType, type);
	}

	/**
	 * Description of a form.
	 *
	 * @param type             item type (data fields, attachment fields included)
	 * @param ids              field id per field name
	 * @param fields           field per field id
	 * @param attachmentFields ids of the attachment fields, in id order
	 */
	public record FormInfo(ItemType type, Map<String, Integer> ids, Map<Integer, Field> fields, List<Integer> attachmentFields)
	{
		/**
		 * Get the id of a field, by its name or by its id written as text (<code>300483500</code>, also
		 * <code>'300483500'</code> as in a qualification). The name wins: an id is taken only when no field has this name.
		 *
		 * @param name field name, or field id as text
		 * @return field id, <code>null</code> if the form has no such field
		 */
		public Integer id(String name)
		{
			Integer id = ids.get(name);
			if (id != null) return id;

			Integer number = number(name);
			return number != null && fields.containsKey(number) ? number : null;
		}

		/**
		 * Get the name of a field.
		 *
		 * @param id field id
		 * @return field name, <code>null</code> if the form has no such field
		 */
		public String name(int id)
		{
			Field field = fields.get(id);
			return field != null ? field.getName() : null;
		}

		/**
		 * Get the AR data type of a field.
		 *
		 * @param id field id
		 * @return data type (<code>Constants.AR_DATA_TYPE_*</code>), 0 if unknown
		 */
		public int dataType(int id)
		{
			Field field = fields.get(id);
			return field != null ? field.getDataType() : 0;
		}

		/**
		 * Tell whether a field holds a system field of the items.
		 *
		 * @param id field id
		 * @return <code>true</code> for a core field mapped to a system field
		 */
		public static boolean isSystem(int id)
		{
			for (int system : SYSTEM_IDS)
			{
				if (id == system) return true;
			}
			return false;
		}

		/**
		 * Get the ids of the fields to return: all data fields, without attachment fields unless asked for.
		 *
		 * @param attachments <code>true</code> to include the attachment fields
		 * @return field ids
		 */
		public int[] allIds(boolean attachments)
		{
			List<Integer> list = new ArrayList<>();
			for (Integer id : fields.keySet())
			{
				if (attachments || !attachmentFields.contains(id)) list.add(id);
			}
			return list.stream().mapToInt(Integer::intValue).toArray();
		}

		private static Integer number(String text)
		{
			if (text == null) return null;

			String digits = text.length() > 2 && text.startsWith("'") && text.endsWith("'") ? text.substring(1, text.length() - 1) : text;
			if (digits.isEmpty() || digits.length() > 10) return null;

            for (int i = 0; i < digits.length(); i++)
			{
				if (!Character.isDigit(digits.charAt(i))) return null;
			}

			try
			{
				return Integer.valueOf(digits);
			}
			catch (NumberFormatException e)
			{
				return null;
			}
		}
	}

	private RemedyFormLoader()
	{
        //nothing hto be done here
	}

	/**
	 * Build the description of a form.
	 *
	 * @param form   form name
	 * @param fields data fields of the form
	 * @return form description
	 */
	public static FormInfo parse(String form, List<Field> fields)
	{
		List<Field> sorted = new ArrayList<>(fields);
		sorted.sort((a, b) -> Integer.compare(a.getFieldID(), b.getFieldID()));

		List<AttributeDefinition> attributes = new ArrayList<>();
		Map<String, Integer> ids = new HashMap<>();
		Map<Integer, Field> byId = new LinkedHashMap<>();
		List<Integer> attachments = new ArrayList<>();

		for (Field field : sorted)
		{
			int id = field.getFieldID();
			String name = field.getName();
			AttributeType type = TYPES.get(field.getDataType());
			if (name == null || type == null) continue;

			ids.put(name, id);
			byId.put(id, field);
			if (type == AttributeType.ATTACHMENT) attachments.add(id);

			int option = field.getFieldOption();
			attributes.add(new AttributeDefinition(String.valueOf(id), name, name, type, DATA_TYPES.get(field.getDataType()), size(field.getFieldLimit()),
					option == Constants.AR_FIELD_OPTION_SYSTEM || option == Constants.AR_FIELD_OPTION_DISPLAY,
					option == Constants.AR_FIELD_OPTION_REQUIRED, null, options(field.getFieldLimit())));
		}

		return new FormInfo(new ItemType(form, form, Collections.singletonList(form), attributes), Map.copyOf(ids),
				Collections.unmodifiableMap(byId), Collections.unmodifiableList(attachments));
	}

	private static Integer size(FieldLimit limit)
	{
		if (!(limit instanceof CharacterFieldLimit)) return null;

		int max = ((CharacterFieldLimit) limit).getMaxLength();

		return max > 0 ? max : null;
	}

	private static EnumSpec options(FieldLimit limit)
	{
		if (!(limit instanceof SelectionFieldLimit)) return null;

		List<EnumOption> options = new ArrayList<>();
		List<EnumItem> items = ((SelectionFieldLimit) limit).getValues();

		if (items != null)
		{
			for (EnumItem item : items) options.add(new EnumOption(item.getEnumItemName(), item.getEnumItemName(), item.getEnumItemNumber(), null));
		}

		return new EnumSpec(EnumMode.DROPDOWN_WITH_NONE, options);
	}
}
