package org.smeasy.core.api.query;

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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Portable query criterion, translated by each adapter into its native query language. A criterion is either a
 * condition on one attribute (<code>attribute operator values</code>) or a logical group of other criteria
 * (<code>AND, OR, NOT</code>). Instances are immutable and created with the static factories.
 */
public final class Criteria
{
	/**
	 * Operator of a criterion.
	 */
	public enum Operator
	{
		/** The attribute equals the value. */
		EQ,

		/** The attribute differs from the value. */
		NE,

		/** The attribute equals one of the values. */
		IN,

		/** The attribute contains the text. */
		LIKE,

		/** The attribute starts with the text. */
		STARTS_WITH,

		/** The attribute is greater than the value. */
		GT,

		/** The attribute is greater than or equal to the value. */
		GE,

		/** The attribute is less than the value. */
		LT,

		/** The attribute is less than or equal to the value. */
		LE,

		/** The attribute is between two values, both included. */
		BETWEEN,

		/** The attribute has no value. */
		EMPTY,

		/** The attribute has a value. */
		NOT_EMPTY,

		/** All the children match. */
		AND,

		/** At least one child matches. */
		OR,

		/** The only child does not match. */
		NOT
	}

	private final Operator operator;
	private final String attribute;
	private final List<Object> values;
	private final List<Criteria> children;

	private Criteria(Operator operator, String attribute, List<Object> values, List<Criteria> children)
	{
		this.operator = operator;
		this.attribute = attribute;
		this.values = Collections.unmodifiableList(values);
		this.children = Collections.unmodifiableList(children);
	}

	private static Criteria condition(Operator operator, String attribute, Object... values)
	{
		Objects.requireNonNull(attribute, "attribute");
		for (Object value : values)
		{
			if (value == null) throw new IllegalArgumentException("Criterion " + operator + " on '" + attribute + "' does not accept null values");
		}

		return new Criteria(operator, attribute, new ArrayList<Object>(Arrays.asList(values)), new ArrayList<Criteria>());
	}

	private static Criteria group(Operator operator, Criteria... children)
	{
		if (children.length == 0) throw new IllegalArgumentException("Criterion " + operator + " requires at least one child");
		for (Criteria child : children) Objects.requireNonNull(child, "child");

		return new Criteria(operator, null, new ArrayList<Object>(), new ArrayList<Criteria>(Arrays.asList(children)));
	}

	/**
	 * Parse criteria written as text, the same for every platform (translated by each adapter), close to an AR
	 * System qualification:
	 * <pre>
	 * 'active' = true AND ('priority' = 1 OR 'priority' = 2) AND '$createdOn' &gt; "2026-01-01 00:00:00"
	 * 'Status' &lt; "Resolved" AND 'Short Description' LIKE "%printer%" AND 'Priority' IN ("Critical", "High")
	 * </pre>
	 * <ul>
	 * 	<li>fields: <code>'name with spaces'</code> or <code>name</code>; system fields <code>'$id'</code>,
	 * 	<code>'$createdOn'</code>, <code>'$createdBy'</code>, <code>'$modifiedOn'</code>, <code>'$modifiedBy'</code>;</li>
	 * 	<li>values: <code>"text"</code> (<code>""</code> or <code>\"</code> for a quote), numbers, <code>true</code>,
	 * 	<code>false</code>, <code>NULL</code>;</li>
	 * 	<li>operators: <code>= != &lt;&gt; &lt; &lt;= &gt; &gt;=</code>, <code>[NOT] LIKE "%text%"</code> (contains;
	 * 	<code>"text%"</code> starts with), <code>[NOT] IN (v1, v2)</code>, <code>BETWEEN v1 AND v2</code>,
	 * 	<code>IS [NOT] NULL</code>;</li>
	 * 	<li>logic: <code>AND</code>, <code>OR</code>, <code>NOT</code>, parentheses; AND binds tighter than OR;
	 * 	keywords in any case.</li>
	 * </ul>
	 * Field names and values are those of the platform (e.g. the priority is <code>1</code> on ServiceNow and
	 * <code>"Critical"</code> on Helix); only the system fields are common.
	 *
	 * @param expression criteria as text
	 * @return criteria
	 * @throws IllegalArgumentException if the expression is not valid (the message gives the position)
	 */
	public static Criteria parse(String expression)
	{
		return QueryParser.parse(expression);
	}

	/**
	 * The attribute equals the value; a <code>null</code> value means {@link #isEmpty(String)}.
	 *
	 * @param attribute attribute name
	 * @param value     value
	 * @return new criterion
	 */
	public static Criteria eq(String attribute, Object value)
	{
		return value != null ? condition(Operator.EQ, attribute, value) : isEmpty(attribute);
	}

	/**
	 * The attribute differs from the value; a <code>null</code> value means {@link #isNotEmpty(String)}.
	 *
	 * @param attribute attribute name
	 * @param value     value
	 * @return new criterion
	 */
	public static Criteria neq(String attribute, Object value)
	{
		return value != null ? condition(Operator.NE, attribute, value) : isNotEmpty(attribute);
	}

	/**
	 * The attribute equals one of the values.
	 *
	 * @param attribute attribute name
	 * @param values    accepted values, at least one
	 * @return new criterion
	 */
	public static Criteria in(String attribute, Object... values)
	{
		if (values.length == 0) throw new IllegalArgumentException("Criterion IN requires at least one value");
		return condition(Operator.IN, attribute, values);
	}

	/**
	 * The attribute equals one of the values.
	 *
	 * @param attribute attribute name
	 * @param values    accepted values, at least one
	 * @return new criterion
	 */
	public static Criteria in(String attribute, Collection<?> values)
	{
		return in(attribute, values.toArray());
	}

	/**
	 * The attribute contains the text.
	 *
	 * @param attribute attribute name
	 * @param text      text, without wildcards
	 * @return new criterion
	 */
	public static Criteria like(String attribute, String text)
	{
		return condition(Operator.LIKE, attribute, text);
	}

	/**
	 * The attribute starts with the text.
	 *
	 * @param attribute attribute name
	 * @param text      text, without wildcards
	 * @return new criterion
	 */
	public static Criteria startsWith(String attribute, String text)
	{
		return condition(Operator.STARTS_WITH, attribute, text);
	}

	/**
	 * The attribute is greater than the value.
	 *
	 * @param attribute attribute name
	 * @param value     value
	 * @return new criterion
	 */
	public static Criteria gt(String attribute, Object value)
	{
		return condition(Operator.GT, attribute, value);
	}

	/**
	 * The attribute is greater than or equal to the value.
	 *
	 * @param attribute attribute name
	 * @param value     value
	 * @return new criterion
	 */
	public static Criteria ge(String attribute, Object value)
	{
		return condition(Operator.GE, attribute, value);
	}

	/**
	 * The attribute is less than the value.
	 *
	 * @param attribute attribute name
	 * @param value     value
	 * @return new criterion
	 */
	public static Criteria lt(String attribute, Object value)
	{
		return condition(Operator.LT, attribute, value);
	}

	/**
	 * The attribute is less than or equal to the value.
	 *
	 * @param attribute attribute name
	 * @param value     value
	 * @return new criterion
	 */
	public static Criteria le(String attribute, Object value)
	{
		return condition(Operator.LE, attribute, value);
	}

	/**
	 * The attribute is between two values, both included.
	 *
	 * @param attribute attribute name
	 * @param lower     lower bound
	 * @param upper     upper bound
	 * @return new criterion
	 */
	public static Criteria between(String attribute, Object lower, Object upper)
	{
		return condition(Operator.BETWEEN, attribute, lower, upper);
	}

	/**
	 * The attribute has no value.
	 *
	 * @param attribute attribute name
	 * @return new criterion
	 */
	public static Criteria isEmpty(String attribute)
	{
		return condition(Operator.EMPTY, attribute);
	}

	/**
	 * The attribute has a value.
	 *
	 * @param attribute attribute name
	 * @return new criterion
	 */
	public static Criteria isNotEmpty(String attribute)
	{
		return condition(Operator.NOT_EMPTY, attribute);
	}

	/**
	 * All the criteria match. A single criterion is returned as it is.
	 *
	 * @param criteria criteria, at least one
	 * @return new criterion
	 */
	public static Criteria and(Criteria... criteria)
	{
		return criteria.length == 1 ? criteria[0] : group(Operator.AND, criteria);
	}

	/**
	 * At least one of the criteria matches. A single criterion is returned as it is.
	 *
	 * @param criteria criteria, at least one
	 * @return new criterion
	 */
	public static Criteria or(Criteria... criteria)
	{
		return criteria.length == 1 ? criteria[0] : group(Operator.OR, criteria);
	}

	/**
	 * The criterion does not match.
	 *
	 * @param criteria criterion
	 * @return new criterion
	 */
	public static Criteria not(Criteria criteria)
	{
		return group(Operator.NOT, criteria);
	}

	/**
	 * Get the operator.
	 *
	 * @return operator
	 */
	public Operator getOperator()
	{
		return operator;
	}

	/**
	 * Check if this criterion is a logical group (<code>AND, OR, NOT</code>).
	 *
	 * @return <code>true</code> for a group, <code>false</code> for a condition on an attribute
	 */
	public boolean isGroup()
	{
		return attribute == null;
	}

	/**
	 * Get the attribute of a condition.
	 *
	 * @return attribute name, <code>null</code> for a group
	 */
	public String getAttribute()
	{
		return attribute;
	}

	/**
	 * Get the first value of a condition.
	 *
	 * @return value, <code>null</code> if the operator takes no value
	 */
	public Object getValue()
	{
		return values.isEmpty() ? null : values.get(0);
	}

	/**
	 * Get the values of a condition (one value, two bounds for <code>BETWEEN</code>, a list for <code>IN</code>).
	 *
	 * @return values, empty for a group or for <code>EMPTY, NOT_EMPTY</code>
	 */
	public List<Object> getValues()
	{
		return values;
	}

	/**
	 * Get the children of a group.
	 *
	 * @return children, empty for a condition
	 */
	public List<Criteria> getChildren()
	{
		return children;
	}

	/**
	 * Compare with another criterion.
	 *
	 * @param other other object
	 * @return <code>true</code> if equal
	 */
	@Override
	public boolean equals(Object other)
	{
		if (this == other) return true;
		if (!(other instanceof Criteria)) return false;

		Criteria criteria = (Criteria) other;
		return operator == criteria.operator && Objects.equals(attribute, criteria.attribute)
				&& values.equals(criteria.values) && children.equals(criteria.children);
	}

	/**
	 * Get the hash code.
	 *
	 * @return hash code
	 */
	@Override
	public int hashCode()
	{
		return Objects.hash(operator, attribute, values, children);
	}

	/**
	 * Get a textual representation of the criterion.
	 *
	 * @return e.g. <code>state EQ [2]</code> or <code>AND[...]</code>
	 */
	@Override
	public String toString()
	{
		return isGroup() ? operator + children.toString() : attribute + " " + operator + (values.isEmpty() ? "" : " " + values);
	}
}
