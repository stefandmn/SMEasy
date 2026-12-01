package org.smeasy.shell.sources;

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

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * XML data (type <code>xml</code>, read only): every child element of the root is a row; its attributes and the
 * text of its child elements are the columns, named by the attribute or element name. The names of the first row
 * give the header; the following rows are aligned on it (new names are ignored). DTDs and external entities are not
 * processed.
 * <pre>
 * &lt;rows&gt;
 *   &lt;row id="1"&gt;&lt;name&gt;Printer&lt;/name&gt;&lt;room&gt;B12&lt;/room&gt;&lt;/row&gt;
 * &lt;/rows&gt;
 * </pre>
 */
final class XmlFormat implements SourceFormat
{
	@Override
	public List<String> types()
	{
		return Collections.singletonList("xml");
	}

	@Override
	public SourceReader reader(Source source, String type, SourceOptions options) throws IOException
	{
		return new Reader(source, options);
	}

	private static final class Reader extends AbstractReader
	{
		private final InputStream in;
		private final XMLStreamReader xml;
		private final List<String> names;
		private List<String> first;

		Reader(Source source, SourceOptions options) throws IOException
		{
			super(options);
			this.in = source.open();
			try
			{
				XMLInputFactory factory = XMLInputFactory.newFactory();
				factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
				factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
				this.xml = factory.createXMLStreamReader(in);
				while (xml.hasNext() && xml.next() != XMLStreamConstants.START_ELEMENT)
				{
					// skip to the root element
				}
			}
			catch (XMLStreamException e)
			{
				in.close();
				throw new IOException("Not valid XML: " + source.name(), e);
			}

			Map<String, String> row = element();
			this.names = row != null ? new ArrayList<>(row.keySet()) : new ArrayList<String>();
			this.first = row != null ? new ArrayList<>(row.values()) : null;
		}

		@Override
		protected List<String> formatHeader()
		{
			return names;
		}

		@Override
		protected List<String> readRow() throws IOException
		{
			if (first != null)
			{
				List<String> row = first;
				first = null;
				return row;
			}

			Map<String, String> row = element();
			if (row == null) return null;

			List<String> values = new ArrayList<>();
			for (String name : names) values.add(row.getOrDefault(name, ""));
			return values;
		}

		private Map<String, String> element() throws IOException
		{
			try
			{
				while (xml.hasNext())
				{
					int event = xml.next();
					if (event == XMLStreamConstants.END_ELEMENT) return null;
					if (event != XMLStreamConstants.START_ELEMENT) continue;

					Map<String, String> row = new LinkedHashMap<>();
					for (int i = 0; i < xml.getAttributeCount(); i++) row.put(xml.getAttributeLocalName(i), xml.getAttributeValue(i));

					while (xml.hasNext())
					{
						event = xml.next();
						if (event == XMLStreamConstants.START_ELEMENT) row.put(xml.getLocalName(), xml.getElementText());
						else if (event == XMLStreamConstants.END_ELEMENT) break;
					}
					return row;
				}
				return null;
			}
			catch (XMLStreamException e)
			{
				throw new IOException("XML error: " + e.getMessage(), e);
			}
		}

		@Override
		public void close() throws IOException
		{
			try
			{
				xml.close();
			}
			catch (XMLStreamException e)
			{
				// nothing more to release
			}
			in.close();
		}
	}
}
