package org.smeasy.shell.actions;

/*
 * Copyright (c) 2026-2027 SMEasy Runtime
 *
 * This library, SMEasy Runtime and API for ServiceNow and BMC Helix,
 * is free software ("Licensed Software"); you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software Foundation;
 * either version 3 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * including but not limited to, the implied warranty of MERCHANTABILITY, NONINFRINGEMENT,
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

import org.smeasy.core.api.Connector;
import org.smeasy.core.spi.PackageSupport;
import org.smeasy.shell.ShellAction;
import org.smeasy.shell.ShellContext;
import org.smeasy.shell.ShellException;
import org.smeasy.shell.ShellOptions;
import org.smeasy.shell.ShellResult;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * <code>package</code>: the packages of configuration changes of a platform ({@link PackageSupport}), listed and
 * exported to an XML file: ServiceNow update sets, AR System packing lists (<code>remedy</code>). The first argument is
 * the operation:
 * <ul>
 * 	<li><code>list [text]</code>: the packages, optionally those whose name contains the text;</li>
 * 	<li><code>export &lt;name|id&gt; -file &lt;file&gt;</code>: the XML file of a package (written to a temporary file
 * 	first, so that a failed export leaves no partial file).</li>
 * 	<li>ServiceNow: the name of <code>export</code> may also be a scoped application (scope or sys_id), exported as
 * 	one update set from the current version of each of its objects, as "Publish to Update Set" gives it; with
 * 	<code>-previous &lt;file&gt;</code> (the update set of the previous release) the objects of that release deleted
 * 	since are exported as deletions. Nothing is written on the instance.</li>
 * </ul>
 * Packages are exported only; the import stays a task of the platform tools.
 */
public final class PackageAction implements ShellAction
{
	@Override
	public String name()
	{
		return "package";
	}

	@Override
	public String description()
	{
		return "List and export the packages of a platform: ServiceNow update sets, AR System packing lists";
	}

	@Override
	public String usage()
	{
		return "package <operation> <name> [-config <conn>] [-file <file>]\n"
				+ "  list [<text>]       the packages (ServiceNow: update sets; remedy: packing lists), optionally those\n"
				+ "                      whose name contains the text\n"
				+ "  export <name|id>    the XML file of a package, to -file (default: <name>.xml); ServiceNow: the update set\n"
				+ "                      as \"Export to XML\" gives it; remedy: the definitions of the packing list's objects\n"
				+ "                      and the packing list itself\n"
				+ "                      ServiceNow: <name> may also be a scoped application (scope or sys_id), exported as\n"
				+ "                      one update set from the current version of each of its objects (\"Publish to Update\n"
				+ "                      Set\"); -previous <file>: update set of the previous release, whose objects deleted\n"
				+ "                      since are exported as deletions; nothing is written on the instance\n"
				+ "  Job files: operation = list|export, name = <name>\n"
				+ "Examples:\n"
				+ "  package list -config pdi\n"
				+ "  package export \"My changes\" -config pdi -file mychanges.xml\n"
				+ "  package export \"SMEasy Changes\" -config itsm -file smeasy-changes.xml\n"
				+ "  package export x_acme_app -config pdi -file x_acme_app-1.1.0.xml -previous x_acme_app-1.0.0.xml";
	}

	@Override
	public ShellResult run(ShellOptions options, ShellContext context)
	{
		String operation = context.text(options.argument(0, "operation"));
		if (operation == null) throw new ShellException("Missing operation: package list|export ...");

		Connector connector = ActionUtility.connector(options, context);
		if (!(connector instanceof PackageSupport))
		{
			throw new ShellException("Packages are not available for the " + connector.type() + " connector '" + connector.name() + "' (ServiceNow and remedy only)");
		}

		PackageSupport packages = (PackageSupport) connector;
		String name = context.text(options.argument(1, "name"));

		switch (operation)
		{
			case "list":
				return list(packages, name, context);
			case "export":
				if (name == null) throw new ShellException("Missing package: package export <name|id> -file <file>");
				String previous = options.get("previous");
				return export(packages, name, options.get("file"), previous != null ? updates(context.file(context.text(previous))) : null, context);
			default:
				throw new ShellException("Unknown operation '" + operation + "' (list, export)");
		}
	}

	private static ShellResult list(PackageSupport packages, String filter, ShellContext context)
	{
		List<List<String>> rows = new ArrayList<>();
		for (PackageSupport.Package found : packages.packages(filter))
		{
			rows.add(Arrays.asList(found.name(), text(found.state()), text(found.application()), found.id()));
		}

		ActionUtility.table(context.out(), Arrays.asList("Name", "State", "Application", "Id"), rows);
		context.out().println(rows.size() + " package(s)");

        return new ShellResult(rows.size(), 0, 0).with("count", rows.size());
	}

	/**
	 * Export a package; <code>previous</code>, when given, is the previous release of an application (ServiceNow).
	 */
	private static ShellResult export(PackageSupport packages, String name, String file, Map<String, String> previous, ShellContext context)
	{
		long start = System.currentTimeMillis();
		Path target = context.file(file != null ? context.text(file) : name.replaceAll("[^A-Za-z0-9._-]+", "_") + ".xml");
		Path temp = target.resolveSibling(target.getFileName() + ".tmp");

		int count;

		try
		{
			if (target.getParent() != null) Files.createDirectories(target.getParent());
			try (OutputStream out = Files.newOutputStream(temp))
			{
				count = previous != null ? packages.exportApplication(name, previous, out) : packages.exportPackage(name, out);
			}
			Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException("Cannot write " + target + ": " + e.getMessage(), e);
		}
		finally
		{
			try
			{
				Files.deleteIfExists(temp);
			}
			catch (IOException e)
			{
				// a temporary file
			}
		}

		long millis = System.currentTimeMillis() - start;
		context.out().println("package: " + name + " exported to " + target + ", " + count + " object(s), " + String.format("%d.%03ds", millis / 1000, millis % 1000));

        return new ShellResult(count, 1, 0).with("file", target.toString()).with("count", count);
	}

	/**
	 * Updates of a ServiceNow update set file that are not deletions, name and payload: the objects of a release.
	 */
	private static Map<String, String> updates(Path file)
	{
		Map<String, String> updates = new HashMap<>();

		try (InputStream in = Files.newInputStream(file))
		{
			XMLInputFactory factory = XMLInputFactory.newInstance();
			factory.setProperty(XMLInputFactory.SUPPORT_DTD, Boolean.FALSE);
			factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, Boolean.FALSE);
			XMLStreamReader xml = factory.createXMLStreamReader(in);

			int depth = 0;
			String update = null;
			String action = null;
			String payload = null;

			while (xml.hasNext())
			{
				int event = xml.next();
				if (event == XMLStreamConstants.START_ELEMENT)
				{
					depth++;
					if (depth == 2 && "sys_update_xml".equals(xml.getLocalName()))
					{
						update = null;
						action = null;
						payload = null;
					}
					else if (depth == 3 && "name".equals(xml.getLocalName())) update = xml.getElementText();
					else if (depth == 3 && "action".equals(xml.getLocalName())) action = xml.getElementText();
					else if (depth == 3 && "payload".equals(xml.getLocalName())) payload = xml.getElementText();

					// getElementText consumed the end of the element
					if (xml.getEventType() == XMLStreamConstants.END_ELEMENT) depth--;
				}
				else if (event == XMLStreamConstants.END_ELEMENT)
				{
					if (depth == 2 && "sys_update_xml".equals(xml.getLocalName()) && update != null && payload != null && !"DELETE".equals(action)) updates.put(update, payload);
					depth--;
				}
			}
			xml.close();
		}
		catch (IOException | XMLStreamException e)
		{
			throw new ShellException("Cannot read the previous update set " + file + ": " + e.getMessage(), e);
		}

		return updates;
	}

	private static String text(String value)
	{
		return value != null ? value : "";
	}
}
