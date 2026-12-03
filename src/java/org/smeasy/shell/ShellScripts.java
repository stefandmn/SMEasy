package org.smeasy.shell;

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
import org.apache.commons.jexl3.JexlBuilder;
import org.apache.commons.jexl3.JexlEngine;
import org.apache.commons.jexl3.JexlException;
import org.apache.commons.jexl3.MapContext;
import org.apache.commons.jexl3.introspection.JexlPermissions;
import org.smeasy.core.api.Connector;
import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.query.ItemQuery;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Conditions, computed values and transformations of the shell commands, in Apache JEXL 3 (optional library,
 * <code>libs/optional/commons-jexl3-*.jar</code>); the only class of the shell that uses JEXL.
 * <p>
 * Scripts see the variables of the command: <code>S</code> (source record), <code>T</code> (matched target record),
 * <code>F</code> (row of a data file), <code>R</code> (record about to be written, in transformations), each a map
 * of attribute values plus <code>$id</code>, <code>$createdOn</code>, ...; and the functions of the
 * <code>smeasy</code> namespace: <code>smeasy:lookup(connector, item, query, attribute)</code>,
 * <code>smeasy:count(connector, item, query)</code>. Scripts are written by the operator and run without
 * restrictions on the Java classes they call.
 */
public final class ShellScripts
{
	private static final Logger log = LoggerFactory.getLogger(ShellScripts.class);

	private final JexlEngine engine;

	/**
	 * Create the script engine of a context.
	 *
	 * @param context context giving the connectors of the functions
	 */
	ShellScripts(ShellContext context)
	{
		Map<String, Object> namespaces = new HashMap<>();
		namespaces.put("smeasy", new Functions(context));

		this.engine = new JexlBuilder().permissions(JexlPermissions.UNRESTRICTED).namespaces(namespaces).strict(false).safe(true).silent(false).cache(256).create();
	}

	/**
	 * Evaluate an expression.
	 *
	 * @param expression JEXL expression
	 * @param variables  variables
	 * @return value
	 * @throws ShellException if the expression is not valid or fails
	 */
	public Object evaluate(String expression, Map<String, Object> variables)
	{
		try
		{
			Object value = engine.createExpression(expression).evaluate(new MapContext(new HashMap<>(variables)));
			log.trace("Expression {} with {} -> {}", expression, variables.keySet(), value);
			return value;
		}
		catch (JexlException e)
		{
			log.debug("Expression {} failed: {}", expression, detail(e));
			throw new ShellException("Expression '" + expression + "' failed: " + detail(e), e);
		}
	}

	/**
	 * Execute a script (several statements, e.g. a transformation).
	 *
	 * @param script    JEXL script
	 * @param variables variables
	 * @return value of the last statement
	 * @throws ShellException if the script is not valid or fails
	 */
	public Object execute(String script, Map<String, Object> variables)
	{
		try
		{
			Object value = engine.createScript(script).execute(new MapContext(new HashMap<>(variables)));
			log.trace("Script {} with {} -> {}", script, variables.keySet(), value);
			return value;
		}
		catch (JexlException e)
		{
			log.debug("Script {} failed: {}", script, detail(e));
			throw new ShellException("Script failed: " + detail(e), e);
		}
	}

	private static String detail(JexlException e)
	{
		Throwable cause = e.getCause();

		return cause != null && cause.getMessage() != null ? cause.getMessage() : e.getMessage();
	}

	/**
	 * Functions of the <code>smeasy</code> namespace.
	 */
	public static final class Functions
	{
		private final ShellContext context;

		Functions(ShellContext context)
		{
			this.context = context;
		}

		/**
		 * Read one attribute of the first item matching a native query.
		 *
		 * @param connector connector name
		 * @param item      item type
		 * @param query     native query
		 * @param attribute attribute, or <code>$id</code>
		 * @return value, <code>null</code> if nothing matches
		 */
		public Object lookup(String connector, String item, String query, String attribute)
		{
			Connector target = context.connector(connector);
			List<CoreItem> found = target.search(ItemQuery.nativeQuery(item, query).limit(1)).items();

            Object value = found.isEmpty() ? null : ShellContext.view(found.get(0)).get(attribute);
			log.trace("smeasy:lookup({}, {}, {}, {}) -> {}", connector, item, query, attribute, value);
			return value;
		}

		/**
		 * Count the items matching a native query.
		 *
		 * @param connector connector name
		 * @param item      item type
		 * @param query     native query
		 * @return number of items
		 */
		public long count(String connector, String item, String query)
		{
			long count = context.connector(connector).count(ItemQuery.nativeQuery(item, query));
			log.trace("smeasy:count({}, {}, {}) -> {}", connector, item, query, count);
			return count;
		}
	}
}
