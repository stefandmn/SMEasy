package org.smeasy.helix.impl;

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
import org.smeasy.core.api.exception.NotSupportedException;
import org.smeasy.core.api.model.Currency;
import org.smeasy.core.api.query.Criteria;
import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.core.api.query.SysAttr;
import org.smeasy.core.api.schema.AttributeDefinition;
import org.smeasy.core.api.schema.AttributeType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * Translates criteria into an AR qualification (<code>q</code> parameter) and sorts into the <code>sort</code>
 * parameter of the AR REST API.
 * <ul>
 * 	<li>fields are referenced by name in single quotes (<code>'Short Description'</code>); core attributes
 * 	(<code>$id</code>, <code>$createdOn</code>, ...) map to the core fields of the form;</li>
 * 	<li>text in double quotes, an inner double quote doubled; numbers as they are; date/time values as epoch
 * 	seconds; <code>null</code> and emptiness as <code>$NULL$</code>;</li>
 * 	<li><code>LIKE</code> uses <code>%</code>; <code>%</code>, <code>_</code> and <code>[</code> in the text are
 * 	wildcards for AR and cannot be escaped;</li>
 * 	<li>sorts are <code>Field Name.asc</code> / <code>.desc</code>, comma separated, always ending with the entry id.</li>
 * </ul>
 * Date/time literals as epoch seconds verified on a Helix server (2026-12-12); to verify: dates and times of day as ISO
 * text, doubled quotes.
 */
public final class HelixQualification
{
	private static final Logger log = LoggerFactory.getLogger(HelixQualification.class);

	private HelixQualification()
	{
        //nothing hto be done here
	}

	/**
	 * Translate criteria.
	 *
	 * @param criteria criteria, <code>null</code> for none
	 * @param form     form description
	 * @return qualification, <code>null</code> when there are no criteria
	 * @throws NotSupportedException if a criterion cannot be expressed
	 */
	public static String criteria(Criteria criteria, HelixFormLoader.FormInfo form)
	{
		String qualification = criteria != null ? condition(criteria, form) : null;
		log.debug("Criteria {} on form {} -> {}", criteria != null ? criteria : "(all)", form.type().name(), qualification != null ? qualification : "(all)");
		return qualification;
	}

	/**
	 * Translate sorts, ending with the entry id as tie-breaker.
	 *
	 * @param sorts sorts
	 * @param form  form description
	 * @return sort parameter
	 */
	public static String sort(List<ItemQuery.Sort> sorts, HelixFormLoader.FormInfo form)
	{
		String id = form.field(HelixFormLoader.REQUEST_ID);
		List<String> parts = new ArrayList<>();
		boolean hasId = false;

		for (ItemQuery.Sort sort : sorts)
		{
			String field = field(sort.attribute(), form);
			hasId |= field.equals(id);
			parts.add(field + (sort.descending() ? ".desc" : ".asc"));
		}
		if (!hasId) parts.add(id + ".asc");

		String sort = String.join(",", parts);
		log.trace("Sorts {} on form {} -> {}", sorts, form.type().name(), sort);
		return sort;
	}

	/**
	 * Get the field name of an attribute.
	 *
	 * @param attribute attribute name or core attribute
	 * @param form      form description
	 * @return field name
	 */
	public static String field(String attribute, HelixFormLoader.FormInfo form)
	{
		SysAttr core = SysAttr.fromAttribute(attribute);
		if (core == null) return attribute;

		switch (core)
		{
			case ID:
				return form.field(HelixFormLoader.REQUEST_ID);
			case CREATED_ON:
				return form.field(HelixFormLoader.CREATE_DATE);
			case CREATED_BY:
				return form.field(HelixFormLoader.SUBMITTER);
			case MODIFIED_ON:
				return form.field(HelixFormLoader.MODIFIED_DATE);
			case MODIFIED_BY:
				return form.field(HelixFormLoader.LAST_MODIFIED_BY);
			default:
				throw new NotSupportedException("Attribute '" + attribute + "' has no equivalent on AR forms");
		}
	}

	private static String condition(Criteria criteria, HelixFormLoader.FormInfo form)
	{
		String condition = conditionOf(criteria, form);
		if (!criteria.isGroup()) log.trace("Condition {} -> {}", criteria, condition);
		return condition;
	}

	private static String conditionOf(Criteria criteria, HelixFormLoader.FormInfo form)
	{
		Criteria.Operator operator = criteria.getOperator();
		switch (operator)
		{
			case AND:
			case OR:
				List<String> parts = new ArrayList<>();
				for (Criteria child : criteria.getChildren()) parts.add("(" + condition(child, form) + ")");
				return String.join(operator == Criteria.Operator.AND ? " AND " : " OR ", parts);
			case NOT:
				return "NOT (" + condition(criteria.getChildren().get(0), form) + ")";
			default:
				break;
		}

		String name = field(criteria.getAttribute(), form);
		String field = "'" + name.replace("'", "''") + "'";
		List<Object> values = dates(criteria.getValues(), form.type().attribute(name));

		switch (operator)
		{
			case EQ:
				return field + " = " + literal(values.get(0));
			case NE:
				return field + " != " + literal(values.get(0));
			case GT:
				return field + " > " + literal(values.get(0));
			case GE:
				return field + " >= " + literal(values.get(0));
			case LT:
				return field + " < " + literal(values.get(0));
			case LE:
				return field + " <= " + literal(values.get(0));
			case BETWEEN:
				return "(" + field + " >= " + literal(values.get(0)) + " AND " + field + " <= " + literal(values.get(1)) + ")";
			case IN:
				List<String> alternatives = new ArrayList<>();
				for (Object value : values) alternatives.add(field + " = " + literal(value));
				return values.size() == 1 ? alternatives.get(0) : "(" + String.join(" OR ", alternatives) + ")";
			case LIKE:
				return field + " LIKE " + text("%" + values.get(0) + "%");
			case STARTS_WITH:
				return field + " LIKE " + text(values.get(0) + "%");
			case EMPTY:
				return field + " = $NULL$";
			case NOT_EMPTY:
				return field + " != $NULL$";
			default:
				throw new NotSupportedException("Criteria cannot be expressed as an AR qualification: " + criteria);
		}
	}

	/**
	 * A date/time written as text (<code>"2026-01-01 00:00:00"</code>, UTC as everywhere in SMEasy, or ISO 8601 with an
	 * offset) on a date/time field becomes an instant, sent as epoch seconds: the server rejects the text
	 * ("The date format is invalid", verified on a Helix server 2026-12-12).
	 */
	private static List<Object> dates(List<Object> values, AttributeDefinition definition)
	{
		if (definition == null || definition.type() != AttributeType.DATETIME) return values;

		List<Object> converted = new ArrayList<>();
		for (Object value : values)
		{
			converted.add(value instanceof String ? instant((String) value) : value);
		}
		return converted;
	}

	private static Object instant(String text)
	{
		String value = text.trim();
		try
		{
			if (value.length() >= 19 && value.charAt(10) == ' ') return LocalDateTime.parse(value.replace(' ', 'T')).toInstant(ZoneOffset.UTC);
			if (value.length() >= 19 && value.charAt(10) == 'T') return OffsetDateTime.parse(value).toInstant();
			if (value.length() == 10 && value.charAt(4) == '-') return LocalDate.parse(value).atStartOfDay(ZoneOffset.UTC).toInstant();
		}
		catch (DateTimeParseException e)
		{
			// not a date: sent as text, the server says what is wrong
		}
		return text;
	}

	private static String literal(Object value)
	{
		if (value == null) return "$NULL$";
		if (value instanceof Integer || value instanceof Long || value instanceof BigDecimal) return value.toString();
		if (value instanceof Number) return new BigDecimal(value.toString()).toPlainString();
		if (value instanceof Boolean) return ((Boolean) value) ? "1" : "0";
		if (value instanceof Instant) return String.valueOf(((Instant) value).getEpochSecond());
		if (value instanceof LocalDate || value instanceof LocalTime) return text(value.toString());
		if (value instanceof Currency) return ((Currency) value).amount().toPlainString();
		return text(String.valueOf(value));
	}

	private static String text(String value)
	{
		return "\"" + value.replace("\"", "\"\"") + "\"";
	}
}
