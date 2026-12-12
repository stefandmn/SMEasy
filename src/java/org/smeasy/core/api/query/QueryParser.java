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

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Parser of the criteria written as text ({@link Criteria#parse(String)}), close to an AR System qualification:
 * <pre>
 * expression := term ( OR term )*
 * term       := factor ( AND factor )*
 * factor     := NOT factor | '(' expression ')' | condition
 * condition  := field ( op value | [NOT] LIKE "text" | [NOT] IN ( value, ... ) | BETWEEN value AND value
 *               | IS [NOT] NULL )
 * op         := = | != | &lt;&gt; | &lt; | &lt;= | &gt; | &gt;=
 * field      := 'name with spaces' | name               (system fields: '$id', '$createdOn', ...)
 * value      := "text" | number | true | false | NULL
 * </pre>
 * Keywords are case-insensitive; AND binds tighter than OR. <code>LIKE "%text%"</code> is "contains",
 * <code>LIKE "text%"</code> "starts with"; <code>= NULL</code> and <code>!= NULL</code> are the same as <code>IS
 * NULL</code> and <code>IS NOT NULL</code>. In a text value a double quote is written <code>""</code> or
 * <code>\"</code>, a backslash <code>\\</code> (needed before a double quote and at the end of the text); any
 * other backslash is kept as it is.
 */
final class QueryParser
{
	private final String text;
	private int position;

	private QueryParser(String text)
	{
		this.text = text;
	}

	/**
	 * Parse an expression.
	 *
	 * @param text expression
	 * @return criteria
	 * @throws IllegalArgumentException if the expression is not valid (the message gives the position)
	 */
	static Criteria parse(String text)
	{
		if (text == null || text.trim().isEmpty()) throw new IllegalArgumentException("Empty expression");

		QueryParser parser = new QueryParser(text);
		Criteria criteria = parser.expression();
		parser.skipSpaces();
		if (parser.position < text.length()) throw parser.error("unexpected '" + parser.rest() + "'");
		return criteria;
	}

	private Criteria expression()
	{
		List<Criteria> terms = new ArrayList<>();
		terms.add(term());
		while (keyword("OR")) terms.add(term());

		return terms.size() == 1 ? terms.get(0) : Criteria.or(terms.toArray(new Criteria[0]));
	}

	private Criteria term()
	{
		List<Criteria> factors = new ArrayList<>();
		factors.add(factor());
		while (keyword("AND")) factors.add(factor());

		return factors.size() == 1 ? factors.get(0) : Criteria.and(factors.toArray(new Criteria[0]));
	}

	private Criteria factor()
	{
		if (keyword("NOT")) return Criteria.not(factor());
		if (symbol("("))
		{
			Criteria inner = expression();
			expect(")");
			return inner;
		}

		return condition();
	}

	private Criteria condition()
	{
		String field = field();

		if (keyword("IS"))
		{
			boolean not = keyword("NOT");
			if (!keyword("NULL")) throw error("expected NULL after IS");
			return not ? Criteria.isNotEmpty(field) : Criteria.isEmpty(field);
		}

		boolean not = keyword("NOT");

		if (keyword("LIKE"))
		{
			Criteria like = like(field, text());
			return not ? Criteria.not(like) : like;
		}

		if (keyword("IN"))
		{
			expect("(");
			List<Object> values = new ArrayList<>();
			do
			{
				values.add(value());
			}
			while (symbol(","));
			expect(")");

			Criteria in = Criteria.in(field, values);
			return not ? Criteria.not(in) : in;
		}

		if (not) throw error("expected LIKE or IN after NOT");

		if (keyword("BETWEEN"))
		{
			Object lower = value();
			if (!keyword("AND")) throw error("expected AND in BETWEEN");
			return Criteria.between(field, lower, value());
		}

		String operator = operator();
		Object value = value();

		switch (operator)
		{
			case "=":
				return value == null ? Criteria.isEmpty(field) : Criteria.eq(field, value);
			case "!=":
			case "<>":
				return value == null ? Criteria.isNotEmpty(field) : Criteria.neq(field, value);
			case "<":
				return Criteria.lt(field, required(value, operator));
			case "<=":
				return Criteria.le(field, required(value, operator));
			case ">":
				return Criteria.gt(field, required(value, operator));
			default:
				return Criteria.ge(field, required(value, operator));
		}
	}

	private Object required(Object value, String operator)
	{
		if (value == null) throw error("NULL cannot be compared with " + operator);
		return value;
	}

	private static Criteria like(String field, String pattern)
	{
		boolean leading = pattern.startsWith("%");
		boolean trailing = pattern.endsWith("%") && pattern.length() > 1;
		String core = pattern.substring(leading ? 1 : 0, pattern.length() - (trailing ? 1 : 0));

		return !leading && trailing ? Criteria.startsWith(field, core) : Criteria.like(field, core);
	}

	private String field()
	{
		skipSpaces();
		if (position >= text.length()) throw error("expected a field");

		if (text.charAt(position) == '\'')
		{
			int end = text.indexOf('\'', position + 1);
			if (end < 0) throw error("field name not closed with '");
			String name = text.substring(position + 1, end);
			if (name.trim().isEmpty()) throw error("empty field name");
			position = end + 1;

			return name;
		}

		int start = position;
		while (position < text.length() && isNameChar(text.charAt(position))) position++;
		if (position == start) throw error("expected a field, found '" + rest() + "'");

		return text.substring(start, position);
	}

	private String operator()
	{
		skipSpaces();

		for (String operator : new String[]{"<=", ">=", "!=", "<>", "=", "<", ">"})
		{
			if (text.startsWith(operator, position))
			{
				position += operator.length();
				return operator;
			}
		}

		throw error("expected an operator (=, !=, <, <=, >, >=, LIKE, IN, BETWEEN, IS NULL)");
	}

	private Object value()
	{
		skipSpaces();

		if (position >= text.length()) throw error("expected a value");

		char c = text.charAt(position);
		if (c == '"') return text();
		if (c == '\'') throw error("a value is written in double quotes (\"text\"); single quotes are for field names");
		if (keyword("NULL")) return null;
		if (keyword("TRUE")) return Boolean.TRUE;
		if (keyword("FALSE")) return Boolean.FALSE;

		int start = position;
		if (c == '-' || c == '+') position++;

        while (position < text.length() && (Character.isDigit(text.charAt(position)) || text.charAt(position) == '.')) position++;

        String number = text.substring(start, position);

        if (number.isEmpty() || number.equals("-") || number.equals("+"))
		{
			position = start;
			throw error("expected a value (\"text\", a number, true, false or NULL), found '" + rest() + "'");
		}

		try
		{
			BigDecimal decimal = new BigDecimal(number);
			if (decimal.scale() <= 0 && decimal.abs().compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) <= 0) return decimal.longValueExact();

            return decimal;
		}
		catch (NumberFormatException | ArithmeticException e)
		{
			position = start;
			throw error("invalid number '" + number + "'");
		}
	}

	private String text()
	{
		skipSpaces();
		if (position >= text.length() || text.charAt(position) != '"') throw error("expected a text in double quotes");

		StringBuilder value = new StringBuilder();
		int i = position + 1;

        while (i < text.length())
		{
			char c = text.charAt(i);

			if (c == '\\' && i + 1 < text.length() && text.charAt(i + 1) == '"')
			{
				value.append('"');
				i += 2;
			}
			else if (c == '\\' && i + 1 < text.length() && text.charAt(i + 1) == '\\')
			{
				value.append('\\');
				i += 2;
			}
			else if (c == '"' && i + 1 < text.length() && text.charAt(i + 1) == '"')
			{
				value.append('"');
				i += 2;
			}
			else if (c == '"')
			{
				position = i + 1;
				return value.toString();
			}
			else
			{
				value.append(c);
				i++;
			}
		}
		throw error("text not closed with \"");
	}

	private boolean keyword(String keyword)
	{
		skipSpaces();

		int end = position + keyword.length();
		if (end > text.length() || !text.substring(position, end).toUpperCase(Locale.ROOT).equals(keyword)) return false;
		if (end < text.length() && isNameChar(text.charAt(end))) return false;

		position = end;

		return true;
	}

	private boolean symbol(String symbol)
	{
		skipSpaces();

		if (!text.startsWith(symbol, position)) return false;

		position += symbol.length();
		return true;
	}

	private void expect(String symbol)
	{
		if (!symbol(symbol)) throw error("expected '" + symbol + "'");
	}

	private void skipSpaces()
	{
		while (position < text.length() && Character.isWhitespace(text.charAt(position))) position++;
	}

	private String rest()
	{
		String rest = text.substring(Math.min(position, text.length()));
		return rest.length() > 20 ? rest.substring(0, 20) + "..." : rest;
	}

	private IllegalArgumentException error(String message)
	{
		return new IllegalArgumentException("Invalid expression at position " + (position + 1) + ": " + message + " in: " + text);
	}

	private static boolean isNameChar(char c)
	{
		return Character.isLetterOrDigit(c) || c == '_' || c == '$' || c == '.' || c == ':' || c == '-';
	}
}
