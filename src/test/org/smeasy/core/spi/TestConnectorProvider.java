package org.smeasy.core.spi;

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
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.query.Criteria;
import org.smeasy.core.api.query.ItemPage;
import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.core.api.schema.ItemType;

import java.util.stream.Stream;

/**
 * Connector provider used by the tests, registered in META-INF/services.
 */
public class TestConnectorProvider implements ConnectorProvider
{
	/** Connector type of the test provider. */
	public static final String TYPE = "test";

	@Override
	public String type()
	{
		return TYPE;
	}

	@Override
	public Connector create(ConnectorConfig config)
	{
		return new Connector()
		{
			@Override
			public String type()
			{
				return TYPE;
			}

			@Override
			public String name()
			{
				return config.name();
			}

			@Override
			public CoreItem newItem(String name)
			{
				return CoreItem.of(name);
			}

			@Override
			public ItemType describe(String name)
			{
				throw new UnsupportedOperationException();
			}

			@Override
			public CoreItem read(ItemQuery select, String id)
			{
				throw new UnsupportedOperationException();
			}

			@Override
			public ItemPage<CoreItem> search(ItemQuery query)
			{
				throw new UnsupportedOperationException();
			}

			@Override
			public Stream<CoreItem> stream(ItemQuery query)
			{
				throw new UnsupportedOperationException();
			}

			@Override
			public long count(ItemQuery query)
			{
				throw new UnsupportedOperationException();
			}

			@Override
			public CoreItem create(CoreItem item)
			{
				throw new UnsupportedOperationException();
			}

			@Override
			public CoreItem update(CoreItem item)
			{
				throw new UnsupportedOperationException();
			}

			@Override
			public CoreItem merge(CoreItem item, String... keyAttributes)
			{
				throw new UnsupportedOperationException();
			}

			@Override
			public CoreItem updateIf(CoreItem item, Criteria condition)
			{
				throw new UnsupportedOperationException();
			}

			@Override
			public void delete(String name, String id)
			{
				throw new UnsupportedOperationException();
			}

			@Override
			public void close()
			{
				//nothing to release
			}
		};
	}
}
