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

import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.query.ItemPage;
import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.shell.ShellAction;
import org.smeasy.shell.ShellContext;
import org.smeasy.shell.ShellOptions;
import org.smeasy.shell.ShellResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * <code>search</code>: a page of items as a table.
 */
public final class SearchAction implements ShellAction
{
	@Override
	public String name()
	{
		return "search";
	}

	@Override
	public String description()
	{
		return "Search items and print them as a table";
	}

	@Override
	public String usage()
	{
		return "search <item> [-config <conn>] [-q <query> | -Q attr=value ... | -where <criteria>] [-select a,b] [-sort a,-b] [-limit 20] [-offset 0] [-total]\n"
				+ ActionUtility.QUERY_HELP
				+ "  -select <a,b>       columns (default: id and display key)\n"
				+ "  -sort <a,-b>        sort, '-' for descending (the id is always the last sort)\n"
				+ "  -limit, -offset     page (default limit 20)\n"
				+ "  -total              print the total number of matches\n"
				+ "Examples: search incident -Q active=true   (default connector)\n"
				+ "          search incident -config pdi -Q active=true -select number,short_description -sort -sys_created_on";
	}

	@Override
	public ShellResult run(ShellOptions options, ShellContext context)
	{
		String item = DescribeAction.required(options, context, 0, "item");
		ItemQuery query = ActionUtility.query(item, options, context, 20);
		ItemPage<CoreItem> page = ActionUtility.connector(options, context).search(query);

		List<String> columns = new ArrayList<>();
		columns.add("$id");

        List<String> select = options.getList("select");

        if (select.isEmpty()) columns.add("$display");
		    else columns.addAll(select);

		List<List<String>> rows = new ArrayList<>();
		List<Map<String, Object>> views = new ArrayList<>();

		for (CoreItem found : page.items())
		{
			views.add(ShellContext.view(found));
			List<String> row = new ArrayList<>();

            for (String column : columns)
                row.add(ActionUtility.text(ActionUtility.value(found, column)));

            rows.add(row);
		}

		ActionUtility.table(context.out(), columns, rows);
		context.out().println(page.items().size() + " item(s)" + (page.total() != null ? " of " + page.total() : "") + (page.hasNext() ? ", more with -offset " + (query.getOffset() + query.getLimit()) : ""));

        return new ShellResult(page.items().size(), 0, 0).with("count", page.items().size()).with("total", page.total())
				.with("items", views).with("first", views.isEmpty() ? null : views.get(0));
	}
}
