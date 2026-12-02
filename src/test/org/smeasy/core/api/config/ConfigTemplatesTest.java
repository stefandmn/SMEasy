package org.smeasy.core.api.config;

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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The connector configuration templates of <code>res/conf</code> are valid configurations once their
 * placeholders (<code>&lt;server&gt;</code>, <code>${env:...}</code>) are filled in. Runs from <code>ant 3.0.TestBuild</code>
 * (system property <code>smeasy.templates</code>).
 */
@EnabledIfSystemProperty(named = "smeasy.templates", matches = ".+")
class ConfigTemplatesTest
{
	@Test
	void templatesAreValidConfigurations() throws IOException
	{
		// connector templates only: smeasy-jdbc / smeasy-kafka.properties are data sources of the shell
		File[] files = new File(System.getProperty("smeasy.templates")).listFiles((dir, name) -> name.startsWith("smeasy-") && name.endsWith(".properties")
				&& !name.equals("smeasy-jdbc.properties") && !name.equals("smeasy-kafka.properties"));
		assertNotNull(files);
		assertEquals(3, files.length);

		for (File file : files)
		{
			Properties properties = new Properties();
			try (Reader in = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8))
			{
				properties.load(in);
			}
			for (String key : properties.stringPropertyNames())
			{
				properties.setProperty(key, properties.getProperty(key).replaceAll("<[a-z]+>", "1"));
			}

			// the name is commented out in the templates (the command line takes the file name)
			if (properties.getProperty("name") == null) properties.setProperty("name", "test");
			ConnectorConfig config = ConfigMapper.fromProperties(properties, value -> value.startsWith("${env:") ? "secret" : value);
			String type = file.getName().substring("smeasy-".length(), file.getName().length() - ".properties".length());

			assertEquals(type, config.type(), file.getName());
			assertEquals(AuthConfig.Type.BASIC, config.auth().type(), file.getName());
			assertEquals("secret", config.auth().password(), file.getName());
			assertTrue(config.extra().isEmpty(), file.getName() + ": only documented keys are active");
		}
	}
}
