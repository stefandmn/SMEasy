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

import org.smeasy.core.api.model.AttachmentAttribute;
import org.smeasy.core.api.model.Attribute;
import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.shell.ShellAction;
import org.smeasy.shell.ShellContext;
import org.smeasy.shell.ShellOptions;
import org.smeasy.shell.ShellResult;

import java.io.PrintStream;
import java.util.List;

/**
 * <code>read</code>: one item by id, all or selected attributes.
 */
public final class ReadAction implements ShellAction
{
	@Override
	public String name()
	{
		return "read";
	}

	@Override
	public String description()
	{
		return "Read one item by id";
	}

	@Override
	public String usage()
	{
		return "read [<conn>] <item> <id> [-select a,b] [-attachments]\n"
				+ "  -select <a,b>       attributes to read (default: all)\n"
				+ "  -attachments        list the attachments too\n"
				+ "Examples: read incident 9d385017c611228701d22104cc95c371   (default connector)\n"
				+ "          read pdi incident 9d385017c611228701d22104cc95c371 -select number,short_description";
	}

	@Override
	public ShellResult run(ShellOptions options, ShellContext context)
	{
		String item = DescribeAction.required(options, context, 1, "item");
		String id = DescribeAction.required(options, context, 2, "id");

		ItemQuery select = ItemQuery.of(item);
		List<String> attributes = options.getList("select");
		if (!attributes.isEmpty()) select.select(attributes.toArray(new String[0]));
		if (options.flag("attachments")) select.withAttachments();
		select.withKeys();

		CoreItem found = context.connector(DescribeAction.required(options, context, 0, "conn")).read(select, id);
		if (found == null)
		{
			context.out().println("No " + item + " with id " + id);
			return ShellResult.NONE.with("found", false).with("item", null);
		}

		print(context.out(), found);
		return new ShellResult(1, 0, 0).with("found", true).with("item", ShellContext.view(found));
	}

	/**
	 * Print an item: system fields, attributes, attachments.
	 *
	 * @param out  output
	 * @param item item
	 */
	static void print(PrintStream out, CoreItem item)
	{
		out.println(item.getName() + " " + item.getId() + (item.getDisplayKey() != null ? " (" + item.getDisplayKey() + ")" : ""));
		for (java.util.Map.Entry<String, String> key : item.getLinkedKeys().entrySet())
		{
			out.println("  [key] " + key.getKey() + " = " + ActionUtility.text(key.getValue()));
		}
		out.println("  $createdOn  = " + ActionUtility.text(item.getCreatedOn()) + " by " + ActionUtility.text(item.getCreatedBy()));
		out.println("  $modifiedOn = " + ActionUtility.text(item.getModifiedOn()) + " by " + ActionUtility.text(item.getModifiedBy()));
		for (Attribute attribute : item.getAttributes())
		{
			if (attribute.getValue() != null) out.println("  " + attribute.getName() + " = " + ActionUtility.text(attribute.getValue()));
		}
		for (AttachmentAttribute attachment : item.getAttachments())
		{
			out.println("  [attachment] " + attachment.getName() + ": " + attachment.getFileName() + " (" + attachment.getContentSize() + " bytes)");
		}
	}
}
