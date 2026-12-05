package org.smeasy.shell.actions;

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

import org.smeasy.core.api.schema.AttributeDefinition;
import org.smeasy.core.api.schema.ItemType;
import org.smeasy.shell.ShellException;
import org.smeasy.shell.ShellAction;
import org.smeasy.shell.ShellContext;
import org.smeasy.shell.ShellOptions;
import org.smeasy.shell.ShellResult;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * <code>describe</code>: the attributes of an item type (table, form).
 */
public final class DescribeAction implements ShellAction
{
	@Override
	public String name()
	{
		return "describe";
	}

	@Override
	public String description()
	{
		return "Describe the attributes of an item type";
	}

	@Override
	public String usage()
	{
		return "describe <item> [-config <conn>]\n"
				+ "  Lists name, label, type, native type, size, mandatory, read-only and number of options of every attribute.\n"
				+ "Examples: describe incident              (default connector)\n"
				+ "          describe incident -config pdi";
	}

	@Override
	public ShellResult run(ShellOptions options, ShellContext context)
	{
		String item = required(options, context, 0, "item");
		ItemType type = ActionUtility.connector(options, context).describe(item);

		List<List<String>> rows = new ArrayList<>();
		for (AttributeDefinition definition : type.attributes())
		{
			rows.add(Arrays.asList(definition.name(), definition.label(), String.valueOf(definition.type()), ActionUtility.text(definition.nativeType()),
					ActionUtility.text(definition.size()), definition.mandatory() ? "yes" : "", definition.readOnly() ? "yes" : "",
					definition.options() != null ? String.valueOf(definition.options().options().size()) : ""));
		}

		context.out().println(type.name() + " (" + type.label() + "), " + rows.size() + " attribute(s)");
		ActionUtility.table(context.out(), Arrays.asList("Attribute", "Label", "Type", "Native", "Size", "Mandatory", "Read-only", "Options"), rows);

		List<String> names = new ArrayList<>();
		for (AttributeDefinition definition : type.attributes()) names.add(definition.name());

        return ShellResult.NONE.with("attributes", names).with("label", type.label());
	}

    /**
     * Get a optional positional argument or option, resolved as a template (e.g. <code>${step.first.$id}</code> in a
     * flow).
     *
     * @param options options
     * @param context context resolving templates
     * @param index   position of the argument
     * @param key     option used when the argument is absent
     * @return value
     */
    static String optional(ShellOptions options, ShellContext context, int index, String key)
    {
        String value = options.argument(index, key);

        if (value != null) value = context.text(value);

        return value;
    }

	/**
	 * Get a required positional argument or option, resolved as a template (e.g. <code>${step.first.$id}</code> in a
	 * flow).
	 *
	 * @param options options
	 * @param context context resolving templates
	 * @param index   position of the argument
	 * @param key     option used when the argument is absent
	 * @return value
	 * @throws org.smeasy.shell.ShellException if neither is given or the value is empty
	 */
	static String required(ShellOptions options, ShellContext context, int index, String key)
	{
		String value = optional(options, context, index, key);

		if (value == null || value.isEmpty()) throw new ShellException("Missing <" + key + "> (argument " + (index + 1) + " or -" + key + ")");

        return value;
	}

 }
