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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.bmc.arsys.api.Constants;
import com.bmc.arsys.api.SortInfo;
import org.smeasy.core.api.exception.NotSupportedException;
import org.smeasy.core.api.model.Currency;
import org.smeasy.core.api.query.Criteria;
import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.core.api.query.SysAttr;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Translates criteria into an AR qualification (parsed by <code>ARServerUser.parseQualification</code>) and sorts
 * into {@link SortInfo}s.
 * <ul>
 * 	<li>fields are referenced by name in single quotes (<code>'Short Description'</code>); core attributes
 * 	(<code>$id</code>, <code>$createdOn</code>, ...) by the id of the core field (<code>'1'</code>, <code>'3'</code>,
 * 	...);</li>
 * 	<li>text in double quotes, an inner double quote doubled; numbers as they are; date/time values as epoch
 * 	seconds; <code>null</code> and emptiness as <code>$NULL$</code>;</li>
 * 	<li><code>LIKE</code> uses <code>%</code>; <code>%</code>, <code>_</code> and <code>[</code> in the text are
 * 	wildcards for AR and cannot be escaped;</li>
 * 	<li>sorts always end with the entry id (field 1).</li>
 * </ul>
 * The same language as the qualifications of the <code>helix</code> adapter (AR REST API).
 */
public final class RemedyQualification
{
	private static final Logger log = LoggerFactory.getLogger(RemedyQualification.class);

	private RemedyQualification()
	{
        //nothing to be done here
	}

	/**
	 * Translate criteria.
	 *
	 * @param criteria criteria, <code>null</code> for none
	 * @return qualification, <code>null</code> when there are no criteria
	 * @throws NotSupportedException if a criterion cannot be expressed
	 */
	public static String criteria(Criteria criteria)
	{
		String qualification = criteria != null ? condition(criteria) : null;
		log.debug("Criteria {} -> {}", criteria != null ? criteria : "(all)", qualification != null ? qualification : "(all)");
		return qualification;
	}

	/**
	 * Translate sorts, ending with the entry id as tie-breaker.
	 *
	 * @param sorts sorts
	 * @param form  form description
	 * @return sorts
	 * @throws NotSupportedException if a sort attribute is not a field of the form
	 */
	public static List<SortInfo> sort(List<ItemQuery.Sort> sorts, RemedyFormLoader.FormInfo form)
	{
		List<SortInfo> result = new ArrayList<>();
		boolean hasId = false;

		for (ItemQuery.Sort sort : sorts)
		{
			int id = fieldId(sort.attribute(), form);
			hasId |= id == RemedyFormLoader.REQUEST_ID;
			result.add(new SortInfo(id, sort.descending() ? Constants.AR_SORT_DESCENDING : Constants.AR_SORT_ASCENDING));
		}
		if (!hasId) result.add(new SortInfo(RemedyFormLoader.REQUEST_ID, Constants.AR_SORT_ASCENDING));

		if (log.isTraceEnabled())
		{
			List<String> text = new ArrayList<>();
			for (SortInfo sort : result) text.add(sort.getFieldID() + (sort.getSortOrder() == Constants.AR_SORT_DESCENDING ? " desc" : " asc"));
			log.trace("Sorts {} -> field ids {}", sorts, text);
		}
		return result;
	}

	/**
	 * Get the field id of an attribute.
	 *
	 * @param attribute attribute name or core attribute
	 * @param form      form description
	 * @return field id
	 * @throws NotSupportedException for an unknown field
	 */
	public static int fieldId(String attribute, RemedyFormLoader.FormInfo form)
	{
		SysAttr core = SysAttr.fromAttribute(attribute);
		if (core != null) return core(core, attribute);

		Integer id = form.id(attribute);
		if (id == null) throw new NotSupportedException("Form '" + form.type().name() + "' has no field '" + attribute + "'");

        return id;
	}

	private static int core(SysAttr core, String attribute)
	{
		switch (core)
		{
			case ID:
				return RemedyFormLoader.REQUEST_ID;
			case CREATED_ON:
				return RemedyFormLoader.CREATE_DATE;
			case CREATED_BY:
				return RemedyFormLoader.SUBMITTER;
			case MODIFIED_ON:
				return RemedyFormLoader.MODIFIED_DATE;
			case MODIFIED_BY:
				return RemedyFormLoader.LAST_MODIFIED_BY;
			default:
				throw new NotSupportedException("Attribute '" + attribute + "' has no equivalent on AR forms");
		}
	}

	private static String field(String attribute)
	{
		SysAttr core = SysAttr.fromAttribute(attribute);
		String name = core != null ? String.valueOf(core(core, attribute)) : attribute;

		return "'" + name.replace("'", "''") + "'";
	}

	private static String condition(Criteria criteria)
	{
		String condition = conditionOf(criteria);
		if (!criteria.isGroup()) log.trace("Condition {} -> {}", criteria, condition);
		return condition;
	}

	private static String conditionOf(Criteria criteria)
	{
		Criteria.Operator operator = criteria.getOperator();
		switch (operator)
		{
			case AND:
			case OR:
				List<String> parts = new ArrayList<>();
				for (Criteria child : criteria.getChildren()) parts.add("(" + condition(child) + ")");
				return String.join(operator == Criteria.Operator.AND ? " AND " : " OR ", parts);
			case NOT:
				return "NOT (" + condition(criteria.getChildren().get(0)) + ")";
			default:
				break;
		}

		String field = field(criteria.getAttribute());
		List<Object> values = criteria.getValues();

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
