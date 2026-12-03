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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRebalanceListener;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smeasy.shell.ShellException;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * Rows of the messages of Kafka topics (<code>type = kafka</code>), e.g. the change events of Oracle GoldenGate for
 * Big Data (Kafka handler, JSON).
 * <p>
 * The source is defined by a properties file (<code>conf/&lt;name&gt;.properties</code> on the command line):
 * <ul>
 * 	<li><code>bootstrap.servers</code>, <code>group.id</code> (required: the consumer group keeps the position),
 * 	<code>topic</code> (one or several, separated by commas);</li>
 * 	<li><code>format</code>: <code>goldengate</code> (default), <code>json</code> or <code>text</code>;</li>
 * 	<li><code>idle.timeout</code>: seconds without a new message after which a read ends (default 5);
 * 	<code>start.timeout</code>: seconds to join the consumer group (default 60);</li>
 * 	<li>every other key is given to the Kafka consumer (<code>security.protocol</code>, <code>sasl.*</code>,
 * 	<code>ssl.*</code>, <code>auto.offset.reset</code> (default <code>earliest</code>), ...).</li>
 * </ul>
 * A row is the content of a message:
 * <ul>
 * 	<li><code>goldengate</code>: the columns of <code>after</code> (of <code>before</code> for a delete), plus
 * 	<code>$op</code> (<code>op_type</code>: I, U, D, T), <code>$table</code>, <code>$ts</code> (<code>op_ts</code>),
 * 	<code>$pos</code>;</li>
 * 	<li><code>json</code>: the object, flattened as by the JSON files (dotted names);</li>
 * 	<li><code>text</code>: <code>$value</code>;</li>
 * 	<li>always: <code>$topic</code>, <code>$partition</code>, <code>$offset</code>, <code>$key</code>,
 * 	<code>$timestamp</code> (UTC); a message that is not valid JSON gives <code>$value</code> and
 * 	<code>$error</code>.</li>
 * </ul>
 * The header is the union of the names seen so far (messages may differ). A read ends when no message arrives for
 * <code>idle.timeout</code>. The position is the offsets of the consumer group, committed by {@link #commit()} (and
 * when partitions are taken away by a rebalance), never automatically: delivery is at-least-once.
 */
public final class KafkaReader implements SourceReader
{
	/** Type of a Kafka source in its definition file */
	public static final String TYPE = "kafka";

	private static final Logger log = LoggerFactory.getLogger(KafkaReader.class);
	private static final ObjectMapper JSON = new ObjectMapper();
	private static final DateTimeFormatter UTC_TEXT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS").withZone(ZoneOffset.UTC);

	/** Keys of the definition used by SMEasy, not given to the Kafka consumer */
	static final Set<String> OWN = new HashSet<>(Arrays.asList("type", "name", "topic", "format", "idle.timeout", "start.timeout", "driver.path",
			"state.path"));

	private final Map<String, String> definition;
	private final Consumer<String, String> consumer;
	private final List<String> topics;
	private final String format;
	private final int limit;
	private final Duration idle;
	private final Duration startup;

	private final List<String> header = new ArrayList<>();
	private final Set<String> names = new HashSet<>();
	private final Deque<ConsumerRecord<String, String>> buffer = new ArrayDeque<>();
	private final Map<TopicPartition, OffsetAndMetadata> pending = new HashMap<>();
	private boolean started;
	private boolean ended;
	private int returned;

	/**
	 * Open the reader of a Kafka source. A static method returning a {@link SourceReader}, so that the callers do not
	 * load this class (and the Kafka client) unless a Kafka source is read.
	 *
	 * @param definition source definition (resolved values)
	 * @param topic      topics overriding the <code>topic</code> key, <code>null</code> for the key
	 * @param limit      maximum rows to return, 0 for all
	 * @return reader
	 */
	public static SourceReader open(Map<String, String> definition, String topic, int limit)
	{
		try
		{
			return new KafkaReader(definition, topic, null, limit);
		}
		catch (NoClassDefFoundError e)
		{
			throw new ShellException("Kafka sources need the Kafka client on the class path (libs/optional/kafka-clients-*.jar)", e);
		}
	}

	/**
	 * Create the reader.
	 *
	 * @param definition source definition
	 * @param topic      topics overriding the <code>topic</code> key, <code>null</code> for the key
	 * @param consumer   consumer to use (tests), <code>null</code> to create it from the definition
	 * @param limit      maximum rows to return, 0 for all
	 */
	KafkaReader(Map<String, String> definition, String topic, Consumer<String, String> consumer, int limit)
	{
		this.definition = definition;
		String topicList = topic != null && !topic.trim().isEmpty() ? topic : definition.get("topic");
		if (topicList == null || topicList.trim().isEmpty()) throw new ShellException("Source " + name() + ": the key topic (or -topic) is required");

		this.topics = new ArrayList<>();
		for (String part : topicList.split(",")) if (!part.trim().isEmpty()) topics.add(part.trim());

		this.format = definition.getOrDefault("format", "goldengate").trim().toLowerCase();
		if (!Arrays.asList("goldengate", "json", "text").contains(format))
		{
			throw new ShellException("Source " + name() + ": unknown format '" + format + "' (goldengate, json, text)");
		}

		this.limit = Math.max(limit, 0);
		this.idle = Duration.ofSeconds(seconds("idle.timeout", 5));
		this.startup = Duration.ofSeconds(seconds("start.timeout", 60));
		this.consumer = consumer != null ? consumer : create();
	}

	private String name()
	{
		String name = definition.get("name");
		return name != null ? name : String.valueOf(definition.get("bootstrap.servers"));
	}

	private long seconds(String key, long fallback)
	{
		String value = definition.get(key);
		if (value == null || value.trim().isEmpty()) return fallback;

		try
		{
			return Long.parseLong(value.trim());
		}
		catch (NumberFormatException e)
		{
			throw new ShellException("Source " + name() + ": " + key + " must be a number of seconds, not '" + value + "'");
		}
	}

	private Consumer<String, String> create()
	{
		if (definition.get("bootstrap.servers") == null) throw new ShellException("Source " + name() + ": the key bootstrap.servers is required");
		if (definition.get("group.id") == null) throw new ShellException("Source " + name() + ": the key group.id is required (it keeps the position)");

		Properties properties = new Properties();
		for (Map.Entry<String, String> entry : definition.entrySet())
		{
			if (!OWN.contains(entry.getKey())) properties.setProperty(entry.getKey(), entry.getValue());
		}
		properties.putIfAbsent(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
		properties.putIfAbsent(ConsumerConfig.CLIENT_ID_CONFIG, "smeasy-" + name());
		properties.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
		properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
		properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());

		try
		{
			return new KafkaConsumer<>(properties);
		}
		catch (KafkaException e)
		{
			throw new ShellException("Source " + name() + ": " + e.getMessage(), e);
		}
	}

	private void start()
	{
		if (started) return;
		started = true;

		consumer.subscribe(topics, new ConsumerRebalanceListener()
		{
			@Override
			public void onPartitionsRevoked(Collection<TopicPartition> partitions)
			{
				// the rows returned so far were processed: keep their position, forget the buffered messages
				Map<TopicPartition, OffsetAndMetadata> done = new HashMap<>();
				for (TopicPartition partition : partitions)
				{
					OffsetAndMetadata offset = pending.remove(partition);
					if (offset != null) done.put(partition, offset);
				}
				if (!done.isEmpty()) consumer.commitSync(done);

				for (Iterator<ConsumerRecord<String, String>> i = buffer.iterator(); i.hasNext(); )
				{
					ConsumerRecord<String, String> record = i.next();
					if (partitions.contains(new TopicPartition(record.topic(), record.partition()))) i.remove();
				}
			}

			@Override
			public void onPartitionsAssigned(Collection<TopicPartition> partitions)
			{
				log.debug("Source {}: partitions {} assigned", name(), partitions);
			}
		});
	}

	@Override
	public List<String> header()
	{
		return Collections.unmodifiableList(new ArrayList<>(header));
	}

	@Override
	public List<String> next() throws IOException
	{
		try
		{
			start();
			if (limit > 0 && returned >= limit) return null;

			long deadline = System.currentTimeMillis() + startup.toMillis();
			while (buffer.isEmpty())
			{
				if (ended || Thread.currentThread().isInterrupted()) return null;

				ConsumerRecords<String, String> records = consumer.poll(idle);
				for (ConsumerRecord<String, String> record : records) buffer.add(record);

				if (!records.isEmpty()) continue;

				// the end: nothing new once the partitions are assigned
				if (!consumer.assignment().isEmpty()) ended = true;
				else if (System.currentTimeMillis() > deadline)
				{
					throw new IOException(name() + ": no partition of " + topics + " assigned within " + startup.getSeconds()
							+ " s (start.timeout): check bootstrap.servers, the topic names, the security settings and the consumer group");
				}
			}

			ConsumerRecord<String, String> record = buffer.poll();
			pending.put(new TopicPartition(record.topic(), record.partition()), new OffsetAndMetadata(record.offset() + 1));
			returned++;

			Map<String, String> values = values(record);
			for (String key : values.keySet())
			{
				if (names.add(key)) header.add(key);
			}

			List<String> row = new ArrayList<>(header.size());
			for (String name : header) row.add(values.get(name));
			return row;
		}
		catch (KafkaException e)
		{
			throw new IOException(name() + ": " + e.getMessage(), e);
		}
	}

	/**
	 * Get the columns of a message (see the class description).
	 *
	 * @param record message
	 * @return values by name
	 */
	Map<String, String> values(ConsumerRecord<String, String> record)
	{
		Map<String, String> values = new LinkedHashMap<>();
		String text = record.value();

		if (format.equals("text") || text == null) values.put("$value", text);
		else
		{
			try
			{
				JsonNode node = JSON.readTree(text);
				if (format.equals("goldengate")) goldengate(node, values);
				else if (node != null && node.isObject()) values.putAll(JsonFormat.flatten(node));
				else values.put("$value", text);
			}
			catch (IOException e)
			{
				log.warn("Source {}: message {}-{}@{} is not JSON: {}", name(), record.topic(), record.partition(), record.offset(), e.getMessage());
				values.put("$value", text);
				values.put("$error", "not JSON: " + e.getMessage());
			}
		}

		values.put("$topic", record.topic());
		values.put("$partition", String.valueOf(record.partition()));
		values.put("$offset", String.valueOf(record.offset()));
		values.put("$key", record.key());
		values.put("$timestamp", record.timestamp() >= 0 ? UTC_TEXT.format(Instant.ofEpochMilli(record.timestamp())) : null);
		return values;
	}

	/**
	 * Columns of a GoldenGate JSON message: <code>after</code> (<code>before</code> for a delete) and the operation.
	 */
	private static void goldengate(JsonNode node, Map<String, String> values)
	{
		String op = text(node.get("op_type"));
		JsonNode image = node.get("D".equals(op) ? "before" : "after");
		if (image == null || !image.isObject()) image = node.get("before");

		if (image != null && image.isObject()) values.putAll(JsonFormat.flatten(image));
		values.put("$op", op);
		values.put("$table", text(node.get("table")));
		values.put("$ts", text(node.get("op_ts")));
		values.put("$pos", text(node.get("pos")));
	}

	private static String text(JsonNode node)
	{
		return node == null || node.isNull() ? null : node.asText();
	}

	@Override
	public int row()
	{
		return returned;
	}

	@Override
	public void commit() throws IOException
	{
		if (pending.isEmpty()) return;

		try
		{
			consumer.commitSync(new HashMap<>(pending));
			pending.clear();
		}
		catch (KafkaException e)
		{
			throw new IOException(name() + ": commit failed: " + e.getMessage(), e);
		}
	}

	@Override
	public void close() throws IOException
	{
		try
		{
			consumer.close();
		}
		catch (KafkaException e)
		{
			throw new IOException(name() + ": " + e.getMessage(), e);
		}
	}
}
