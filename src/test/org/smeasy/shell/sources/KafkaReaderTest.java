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

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.smeasy.shell.ShellException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link KafkaReader} on the mock consumer of the Kafka client (no broker).
 */
class KafkaReaderTest
{
	private static final String TOPIC = "gg.HR.USERS";
	private static final TopicPartition PARTITION = new TopicPartition(TOPIC, 0);

	private static Map<String, String> definition(String format)
	{
		Map<String, String> definition = new LinkedHashMap<>();
		definition.put("name", "gg-users");
		definition.put("type", "kafka");
		definition.put("bootstrap.servers", "localhost:9092");
		definition.put("group.id", "smeasy-test");
		definition.put("topic", TOPIC);
		if (format != null) definition.put("format", format);
		return definition;
	}

	private static MockConsumer<String, String> consumer(String... values)
	{
		MockConsumer<String, String> consumer = new MockConsumer<>("earliest");
		consumer.updateBeginningOffsets(Collections.singletonMap(PARTITION, 0L));
		consumer.schedulePollTask(() -> {
			consumer.rebalance(Collections.singletonList(PARTITION));
			for (int i = 0; i < values.length; i++) consumer.addRecord(new ConsumerRecord<>(TOPIC, 0, i, "k" + i, values[i]));
		});
		return consumer;
	}

	private static List<Map<String, String>> rows(KafkaReader reader) throws IOException
	{
		List<Map<String, String>> rows = new ArrayList<>();
		for (List<String> row = reader.next(); row != null; row = reader.next())
		{
			Map<String, String> values = new LinkedHashMap<>();
			List<String> header = reader.header();
			for (int i = 0; i < row.size(); i++) values.put(header.get(i), row.get(i));
			rows.add(values);
		}
		return rows;
	}

	@Test
	void goldenGateMessages() throws IOException
	{
		MockConsumer<String, String> consumer = consumer(
				"{\"table\":\"HR.USERS\",\"op_type\":\"I\",\"op_ts\":\"2026-12-02 10:00:00.000000\",\"pos\":\"00000000010000001234\","
						+ "\"after\":{\"LOGIN\":\"jdoe\",\"EMAIL\":\"jdoe@corp.com\"}}",
				"{\"table\":\"HR.USERS\",\"op_type\":\"U\",\"before\":{\"LOGIN\":\"jdoe\",\"EMAIL\":\"jdoe@corp.com\"},"
						+ "\"after\":{\"LOGIN\":\"jdoe\",\"EMAIL\":\"john.doe@corp.com\",\"PHONE\":\"123\"}}",
				"{\"table\":\"HR.USERS\",\"op_type\":\"D\",\"before\":{\"LOGIN\":\"asmith\",\"EMAIL\":\"asmith@corp.com\"}}",
				"not json");

		try (KafkaReader reader = new KafkaReader(definition(null), null, consumer, 0))
		{
			List<Map<String, String>> rows = rows(reader);
			assertEquals(4, rows.size());

			assertEquals("jdoe", rows.get(0).get("LOGIN"));
			assertEquals("I", rows.get(0).get("$op"));
			assertEquals("HR.USERS", rows.get(0).get("$table"));
			assertEquals("2026-12-02 10:00:00.000000", rows.get(0).get("$ts"));
			assertEquals("0", rows.get(0).get("$offset"));
			assertEquals("k0", rows.get(0).get("$key"));

			assertEquals("john.doe@corp.com", rows.get(1).get("EMAIL"), "update: the after image");
			assertEquals("123", rows.get(1).get("PHONE"));
			assertEquals("asmith", rows.get(2).get("LOGIN"), "delete: the before image");
			assertEquals("D", rows.get(2).get("$op"));
			assertNull(rows.get(2).get("PHONE"), "a column the message does not have");
			assertEquals("not json", rows.get(3).get("$value"));
			assertTrue(rows.get(3).get("$error").startsWith("not JSON"));

			assertTrue(reader.header().containsAll(Arrays.asList("LOGIN", "EMAIL", "PHONE", "$op", "$value", "$error")), "union of the names");
			assertEquals(4, reader.row());

			assertTrue(consumer.committed(Collections.singleton(PARTITION)).isEmpty() || consumer.committed(Collections.singleton(PARTITION)).get(PARTITION) == null);
			reader.commit();
			assertEquals(4, consumer.committed(Collections.singleton(PARTITION)).get(PARTITION).offset(), "the next offset to read");
		}
	}

	@Test
	void jsonTextAndLimit() throws IOException
	{
		try (KafkaReader reader = new KafkaReader(definition("json"), null, consumer("{\"user\":{\"login\":\"jdoe\"},\"tags\":[1,2]}"), 0))
		{
			Map<String, String> row = rows(reader).get(0);
			assertEquals("jdoe", row.get("user.login"));
			assertEquals("[1,2]", row.get("tags"));
		}

		try (KafkaReader reader = new KafkaReader(definition("text"), null, consumer("a", "b", "c"), 2))
		{
			List<Map<String, String>> rows = rows(reader);
			assertEquals(2, rows.size());
			assertEquals("b", rows.get(1).get("$value"));
		}
	}

	@Test
	void commitOnlyWhatWasReturned() throws IOException
	{
		MockConsumer<String, String> consumer = consumer("{\"op_type\":\"I\",\"after\":{\"A\":\"1\"}}", "{\"op_type\":\"I\",\"after\":{\"A\":\"2\"}}",
				"{\"op_type\":\"I\",\"after\":{\"A\":\"3\"}}");
		try (KafkaReader reader = new KafkaReader(definition(null), null, consumer, 0))
		{
			reader.next();
			reader.next();
			reader.commit();
			assertEquals(2, consumer.committed(Collections.singleton(PARTITION)).get(PARTITION).offset());
		}
	}

	@Test
	void errors()
	{
		Map<String, String> noTopic = definition(null);
		noTopic.remove("topic");
		assertThrows(ShellException.class, () -> new KafkaReader(noTopic, null, new MockConsumer<String, String>("earliest"), 0));
		assertThrows(ShellException.class, () -> new KafkaReader(definition("avro"), null, new MockConsumer<String, String>("earliest"), 0));

		Map<String, String> noGroup = definition(null);
		noGroup.remove("group.id");
		assertThrows(ShellException.class, () -> KafkaReader.open(noGroup, null, 0), "the group keeps the position");
	}
}
