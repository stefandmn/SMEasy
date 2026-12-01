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

/**
 * A shell command (an action): plain Java on top of {@link org.smeasy.core.api.Connector},
 * executed the same way from the Karaf console, the standalone command line or a job file.
 */
public interface ShellAction
{
	/**
	 * Get the name of the action, e.g. <code>data</code>.
	 *
	 * @return name
	 */
	String name();

	/**
	 * Get a one-line description.
	 *
	 * @return description
	 */
	String description();

	/**
	 * Get the help text: syntax, options and examples.
	 *
	 * @return help text
	 */
	String usage();

	/**
	 * Run the action.
	 *
	 * @param options options of the action
	 * @param context execution context (connectors, output, variables)
	 * @return counters
	 * @throws ShellException on wrong usage
	 */
	ShellResult run(ShellOptions options, ShellContext context);
}
