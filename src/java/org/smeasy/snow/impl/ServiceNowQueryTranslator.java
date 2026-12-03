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
import org.smeasy.core.api.exception.NotSupportedException;
import org.smeasy.core.api.exception.ValidationException;
import org.smeasy.core.api.query.Criteria;
import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.core.api.query.SysAttr;
import org.smeasy.core.spi.QueryTranslator;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Translates portable criteria into a ServiceNow encoded query.
 * <ul>
 * 	<li><code>And</code> joins with <code>^</code>; <code>Or</code> of simple conditions with <code>^OR</code>;
 * 	a top-level <code>Or</code> of groups with <code>^NQ</code>. Other nestings are not expressible.</li>
 * 	<li>Sorting: <code>^ORDERBY</code> / <code>^ORDERBYDESC</code>, always ending with <code>^ORDERBYsys_id</code>.</li>
 * 	<li>Attribute names are checked (letters, digits, <code>_</code>, dot-walk <code>.</code>); values containing
 * 	<code>^</code> are rejected, since ServiceNow has no documented escaping (to verify).</li>
 * </ul>
 */
public final class ServiceNowQueryTranslator implements QueryTranslator
{
	private static final Logger log = LoggerFactory.getLogger(ServiceNowQueryTranslator.class);

	/** Native names of the system fields. */
	public static final Map<SysAttr, String> SYSTEM_FIELDS = Map.of(
			SysAttr.ID, "sys_id", SysAttr.CREATED_ON, "sys_created_on", SysAttr.CREATED_BY, "sys_created_by",
			SysAttr.MODIFIED_ON, "sys_updated_on", SysAttr.MODIFIED_BY, "sys_updated_by");

	private static final Pattern FIELD = Pattern.compile("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*");
	private static final Pattern ORDER_BY_ID = Pattern.compile("ORDERBY(DESC)?sys_id(\\^|$)");

	@Override
	public String translate(Criteria criteria, List<ItemQuery.Sort> sorts)
	{
		List<String> parts = new ArrayList<>();

		String condition = encode(criteria);
		if (!condition.isEmpty()) parts.add(condition);

		boolean byId = false;
		for (ItemQuery.Sort sort : sorts)
		{
			String field = field(sort.attribute());
			byId |= field.equals("sys_id");
			parts.add((sort.descending() ? "ORDERBYDESC" : "ORDERBY") + field);
		}

		if (!byId) parts.add("ORDERBYsys_id");

		String query = String.join("^", parts);
		log.debug("Query {} sorted by {} -> {}", criteria != null ? criteria : "(all)", sorts, query);
		return query;
	}

	/**
	 * Translate criteria without sorting (e.g. for counting).
	 *
	 * @param criteria criteria, <code>null</code> for all records
	 * @return encoded query, empty for all records
	 */
	public String criteria(Criteria criteria)
	{
		String query = encode(criteria);
		log.debug("Criteria {} -> {}", criteria != null ? criteria : "(all)", query.isEmpty() ? "(all)" : query);
		return query;
	}

	private String encode(Criteria criteria)
	{
		if (criteria == null) return "";

		if (criteria.getOperator() == Criteria.Operator.OR && !allSimple(criteria.getChildren()))
		{
			List<String> groups = new ArrayList<>();
			for (Criteria child : criteria.getChildren()) groups.add(group(child));

			return String.join("^NQ", groups);
		}

		return group(criteria);
	}

	/**
	 * Append the identifier tie-breaker to a native query, unless it already sorts on the identifier.
	 *
	 * @param nativeQuery native encoded query
	 * @return query with tie-breaker
	 */
	public String withTieBreaker(String nativeQuery)
	{
		if (nativeQuery == null || nativeQuery.trim().isEmpty()) return "ORDERBYsys_id";
		if (ORDER_BY_ID.matcher(nativeQuery).find()) return nativeQuery;

		log.debug("Native query {}: sorted by sys_id too", nativeQuery);
		return nativeQuery + "^ORDERBYsys_id";
	}

	/**
	 * Get the native name of an attribute, translating the reserved names of the system fields.
	 *
	 * @param attribute attribute name
	 * @return native field name
	 * @throws ValidationException if the name is not a valid field name
	 */
	public static String field(String attribute)
	{
		SysAttr coreAttr = SysAttr.fromAttribute(attribute);
		String field = coreAttr != null ? SYSTEM_FIELDS.get(coreAttr) : attribute;

        if (!FIELD.matcher(field).matches()) throw new ValidationException("Invalid attribute name '" + attribute + "'", List.of());

		return field;
	}

	private String group(Criteria criteria)
	{
		if (criteria.getOperator() != Criteria.Operator.AND) return conjunct(criteria);

		List<String> parts = new ArrayList<>();
		for (Criteria child : criteria.getChildren()) parts.add(conjunct(child));

		return String.join("^", parts);
	}

	private String conjunct(Criteria criteria)
	{
		switch (criteria.getOperator())
		{
			case AND:
				return group(criteria);
			case OR:
				if (!allSimple(criteria.getChildren())) throw unsupported(criteria);
				List<String> parts = new ArrayList<>();
				for (Criteria child : criteria.getChildren()) parts.add(condition(child));
				return String.join("^OR", parts);
			default:
				return condition(criteria);
		}
	}

	private static boolean allSimple(List<Criteria> criteria)
	{
		for (Criteria child : criteria)
		{
			Criteria.Operator operator = child.getOperator();
			if (operator == Criteria.Operator.AND || operator == Criteria.Operator.OR || operator == Criteria.Operator.BETWEEN) return false;
		}

		return true;
	}

	private String condition(Criteria criteria)
	{
		String condition = conditionOf(criteria);
		log.trace("Condition {} -> {}", criteria, condition);
		return condition;
	}

	private String conditionOf(Criteria criteria)
	{
		if (criteria.getOperator() == Criteria.Operator.NOT) return negation(criteria);
		if (criteria.isGroup()) throw unsupported(criteria);

		String field = field(criteria.getAttribute());
		Object value = criteria.getValue();

		switch (criteria.getOperator())
		{
			case EQ:
				return field + "=" + value(value);
			case NE:
				return field + "!=" + value(value);
			case IN:
				return field + "IN" + list(criteria.getValues());
			case LIKE:
				return field + "LIKE" + value(value);
			case STARTS_WITH:
				return field + "STARTSWITH" + value(value);
			case GT:
				return field + ">" + value(value);
			case GE:
				return field + ">=" + value(value);
			case LT:
				return field + "<" + value(value);
			case LE:
				return field + "<=" + value(value);
			case BETWEEN:
				return field + ">=" + value(value) + "^" + field + "<=" + value(criteria.getValues().get(1));
			case EMPTY:
				return field + "ISEMPTY";
			case NOT_EMPTY:
				return field + "ISNOTEMPTY";
			default:
				throw unsupported(criteria);
		}
	}

	private String negation(Criteria not)
	{
		Criteria inner = not.getChildren().get(0);
		if (inner.getOperator() == Criteria.Operator.NOT) return condition(inner.getChildren().get(0));
		if (inner.isGroup()) throw unsupported(not);

		String field = field(inner.getAttribute());
		Object value = inner.getValue();

		switch (inner.getOperator())
		{
			case EQ:
				return field + "!=" + value(value);
			case NE:
				return field + "=" + value(value);
			case IN:
				return field + "NOT IN" + list(inner.getValues());
			case LIKE:
				return field + "NOT LIKE" + value(value);
			case GT:
				return field + "<=" + value(value);
			case GE:
				return field + "<" + value(value);
			case LT:
				return field + ">=" + value(value);
			case LE:
				return field + ">" + value(value);
			case EMPTY:
				return field + "ISNOTEMPTY";
			case NOT_EMPTY:
				return field + "ISEMPTY";
			default:
				throw unsupported(not);
		}
	}

	private static String value(Object value)
	{
		String text = ServiceNowValues.encode(value);
		if (text.contains("^")) throw new ValidationException("Query value '" + text + "' contains '^', which cannot be used in an encoded query", List.of());

		return text;
	}

	private static String list(List<Object> values)
	{
		List<String> texts = new ArrayList<>();

		for (Object value : values)
		{
			String text = value(value);
			if (text.contains(",")) throw new ValidationException("IN value '" + text + "' contains ',', which cannot be used in an encoded query", List.of());
			texts.add(text);
		}

		return String.join(",", texts);
	}

	private static NotSupportedException unsupported(Criteria criteria)
	{
		return new NotSupportedException("Criteria cannot be expressed as a ServiceNow encoded query: " + criteria
				+ " (use a native query)");
	}
}
