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

import org.smeasy.core.api.Connector;
import org.smeasy.core.api.model.AttachmentAttribute;
import org.smeasy.core.api.model.AttachmentContent;
import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.shell.ShellAction;
import org.smeasy.shell.ShellContext;
import org.smeasy.shell.ShellException;
import org.smeasy.shell.ShellOptions;
import org.smeasy.shell.ShellResult;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * <code>attachment</code>: list, download, add or remove the attachments of an item.
 */
public final class AttachmentAction implements ShellAction
{
	@Override
	public String name()
	{
		return "attachment";
	}

	@Override
	public String description()
	{
		return "List, download, add or remove the attachments of an item";
	}

	@Override
	public String usage()
	{
		return "attachment <item> <id> [-config <conn>] [-get <name> -file <path>] [-add <path>] [-remove <name>]\n"
				+ "  (no option)         list the attachments\n"
				+ "  -get <name>         download the attachment with this file name (or attribute name) to -file (a file or a\n"
				+ "                      folder; default: same name)\n"
				+ "  -add <path>         add a file\n"
				+ "  -remove <name>      remove the attachment with this file name (or attribute name)\n"
				+ "Examples: attachment incident 9d385017c611228701d22104cc95c371   (default connector: list)\n"
				+ "          attachment incident 9d385017c611228701d22104cc95c371 -config pdi -add ./report.pdf";
	}

	@Override
	public ShellResult run(ShellOptions options, ShellContext context)
	{
		String item = DescribeAction.required(options, context, 0, "item");
		String id = DescribeAction.required(options, context, 1, "id");
		Connector connector = ActionUtility.connector(options, context);

		CoreItem found = connector.read(ItemQuery.of(item).withAttachments(), id);
		if (found == null) throw new ShellException("No " + item + " with id " + id);

		if (options.has("get")) return get(found, options, context);
		if (options.has("add") || options.has("remove"))
		{
			if (options.has("remove")) found.removeAttachment(attachment(found, context.text(options.get("remove"))));
			if (options.has("add"))
			{
				Path file = context.file(context.text(options.get("add")));
				if (!Files.isRegularFile(file)) throw new ShellException("No file " + file);
				found.addAttachment(file.getFileName().toString(), AttachmentContent.ofFile(file, null));
			}
			connector.update(found);
			context.out().println("Attachments of " + item + " " + id + " updated");
			return new ShellResult(1, 1, 0);
		}

		List<List<String>> rows = new ArrayList<>();
		for (AttachmentAttribute attachment : found.getAttachments())
		{
			rows.add(Arrays.asList(attachment.getName(), attachment.getFileName(), attachment.getContentType(), String.valueOf(attachment.getContentSize()),
					ActionUtility.text(attachment.getCreatedOn())));
		}
		ActionUtility.table(context.out(), Arrays.asList("Attribute", "File", "Type", "Size", "Created"), rows);
		return new ShellResult(rows.size(), 0, 0);
	}

	private static ShellResult get(CoreItem found, ShellOptions options, ShellContext context)
	{
		AttachmentAttribute attachment = attachment(found, context.text(options.get("get")));
		Path file = context.file(context.text(options.get("file", attachment.getFileName())));
		// a folder (existing, or given with a trailing separator): the file goes in it, under its own name
		String given = options.get("file");
		if (Files.isDirectory(file) || given != null && (given.endsWith("/") || given.endsWith("\\"))) file = file.resolve(attachment.getFileName());

		try (InputStream in = attachment.getContent().openStream())
		{
			if (file.getParent() != null) Files.createDirectories(file.getParent());
			long size = Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
			context.out().println(attachment.getFileName() + ": " + size + " bytes written to " + file);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException("Cannot write " + file + ": " + e.getMessage(), e);
		}
		return new ShellResult(1, 1, 0);
	}

	private static AttachmentAttribute attachment(CoreItem item, String name)
	{
		for (AttachmentAttribute attachment : item.getAttachments())
		{
			if (name.equals(attachment.getFileName()) || name.equals(attachment.getName())) return attachment;
		}
		throw new ShellException("No attachment '" + name + "' on " + item.getName() + " " + item.getId());
	}
}
