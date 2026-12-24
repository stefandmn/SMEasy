package org.smeasy.remedy;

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

import com.bmc.arsys.api.ARException;
import com.bmc.arsys.api.ARServerUser;
import com.bmc.arsys.api.Constants;
import com.bmc.arsys.api.Entry;
import com.bmc.arsys.api.OutputInteger;
import com.bmc.arsys.api.SortInfo;
import com.bmc.arsys.api.StructItemInfo;
import com.bmc.arsys.api.Timestamp;
import com.bmc.arsys.api.Value;
import org.smeasy.core.api.Connector;
import org.smeasy.core.api.SMEasy;
import org.smeasy.core.api.config.AuthConfig;
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.config.KeyConfig;
import org.smeasy.core.api.config.RetryPolicy;
import org.smeasy.core.api.exception.ConflictException;
import org.smeasy.core.api.exception.ConnectorConfigException;
import org.smeasy.core.api.exception.ErrorDetails;
import org.smeasy.core.api.exception.FieldError;
import org.smeasy.core.api.exception.ItemNotFoundException;
import org.smeasy.core.api.exception.SMEasyException;
import org.smeasy.core.api.exception.ValidationException;
import org.smeasy.core.api.model.AttachmentAttribute;
import org.smeasy.core.api.model.Attribute;
import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.query.Criteria;
import org.smeasy.core.api.query.ItemPage;
import org.smeasy.core.api.query.ItemQuery;
import org.smeasy.core.api.query.SysAttr;
import org.smeasy.core.api.schema.AttributeDefinition;
import org.smeasy.core.api.schema.AttributeType;
import org.smeasy.core.api.schema.ItemType;
import org.smeasy.core.spi.MergeSupport;
import org.smeasy.core.spi.PackageSupport;
import org.smeasy.remedy.impl.RemedyErrors;
import org.smeasy.remedy.impl.RemedyFormLoader;
import org.smeasy.remedy.impl.RemedyQualification;
import org.smeasy.remedy.impl.RemedySession;
import org.smeasy.remedy.impl.RemedySettings;
import org.smeasy.remedy.impl.RemedyValues;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Connector to BMC Remedy / Helix AR System over the AR Java API (RPC), for on-premise servers. Thread-safe (the
 * calls of one connector are serialized on one AR session, or spread over <code>sessions</code> AR sessions); create it once and close it when no longer needed
 * (closing logs out the AR session).
 * <pre>
 * RemedyConnector remedy = RemedyConnector.create(ConnectorConfig.builder()
 *         .name("itsm").type("remedy").url("arsys://&lt;server&gt;:&lt;port&gt;")
 *         .auth(AuthConfig.basic(user, password))
 *         .build());
 * </pre>
 * The URL names the AR server and its TCP port (<code>arsys://server:port</code>; without a port the port mapper is
 * used). Item names are form names, attribute names are field names, the item id is the Request ID (field 1), like
 * the <code>helix</code> adapter, so that both adapters give the same items for the same forms. Adapter settings
 * are read from {@link ConnectorConfig#extra()}, see {@link RemedySettings}.
 * <p>
 * <b>The AR Java API is not part of SMEasy and is never redistributed</b>: the application provides the BMC jars
 * (<code>arapi*.jar</code> and the logging library it needs) on its class path, or as an OSGi bundle exporting
 * <code>com.bmc.arsys.api</code>. Notes:
 * <ul>
 * 	<li>user name and password are configured as <code>auth.type = basic</code>;</li>
 * 	<li>the metadata of a form is loaded (and cached) on first use;</li>
 * 	<li>AR has no record version: {@link CoreItem#getVersion()} is <code>null</code>, <code>$version</code> cannot be
 * 	queried;</li>
 * 	<li>{@link #count} and {@link ItemQuery#withTotal()} use the number of matches returned by the server;</li>
 * 	<li>attachments are attachment fields: a new attachment goes to the first free attachment field of the form and
 * 	is written with the entry; a create or update is followed by a read of the entry;</li>
 * 	<li>reads, searches and deletes are retried following {@link ConnectorConfig#retry()} when the error is
 * 	retryable; creates and updates never;</li>
 * 	<li>{@link #merge} is one call (<code>mergeEntry</code>, the server decides update or create), by a search only
 * 	for new attachments; {@link #updateIf} is not atomic (search, then write, then check).</li>
 * </ul>
 */
public final class RemedyConnector implements Connector, PackageSupport, MergeSupport
{
	private static final Logger log = LoggerFactory.getLogger(RemedyConnector.class);

	/** Connector type. */
	public static final String TYPE = "remedy";

	/** URL scheme of the AR server address. */
	public static final String SCHEME = "arsys";

	/** Server information read by {@link #info()}, by AR server information id (never the database password). */
	private static final Map<Integer, String> SERVER_INFO = new LinkedHashMap<>();

	static
	{
		SERVER_INFO.put(Constants.AR_SERVER_INFO_VERSION, "version");
		SERVER_INFO.put(Constants.AR_SERVER_INFO_SERVER_NAME, "server_name");
		SERVER_INFO.put(Constants.AR_SERVER_INFO_HOSTNAME, "hostname");
		SERVER_INFO.put(Constants.AR_SERVER_INFO_FULL_HOSTNAME, "full_hostname");
		SERVER_INFO.put(Constants.AR_SERVER_INFO_OS, "os");
		SERVER_INFO.put(Constants.AR_SERVER_INFO_HARDWARE, "hardware");
		SERVER_INFO.put(Constants.AR_SERVER_INFO_SERVER_DIR, "server_dir");
		SERVER_INFO.put(Constants.AR_SERVER_INFO_DB_TYPE, "db_type");
		SERVER_INFO.put(Constants.AR_SERVER_INFO_DB_VERSION, "db_version");
		SERVER_INFO.put(Constants.AR_SERVER_INFO_DB_NAME, "db_name");
		SERVER_INFO.put(Constants.AR_SERVER_INFO_SERVER_LANG, "server_lang");
		SERVER_INFO.put(Constants.AR_SERVER_INFO_TCD_TCP_PORT, "tcd_tcp_port");
	}

	/** Default linked keys of the AR forms: Instance ID (field 179) and Record ID (field 379). */
	private static final Map<String, String> LINKED_KEYS = new LinkedHashMap<>();

	static
	{
		LINKED_KEYS.put("instance", "179");
		LINKED_KEYS.put("record", "379");
	}

	private final ConnectorConfig config;
	private final RemedySettings settings;
	private final KeyConfig keyConfig;
	private final RemedySession session;
	private final RemedyErrors errors;
	private final Map<String, RemedyFormLoader.FormInfo> forms = new ConcurrentHashMap<>();
	private volatile boolean closed;

	private RemedyConnector(ConnectorConfig config, RemedySession session)
	{
		this.config = config;
		this.settings = RemedySettings.from(config);
		this.keyConfig = KeyConfig.from(config);
		this.session = session;
		this.errors = new RemedyErrors(config.name());
	}

	/**
	 * Create a connector. Nothing is sent to the server before the first operation.
	 *
	 * @param config connector configuration, of type {@value #TYPE}, with a URL <code>arsys://server[:port]</code> and
	 *               basic credentials
	 * @return new connector
	 * @throws ConnectorConfigException if the configuration is not valid for this adapter
	 */
	public static RemedyConnector create(ConnectorConfig config)
	{
		check(config);
		RemedySettings settings = RemedySettings.from(config);
		if (settings.sessions() == 1) return new RemedyConnector(config, new RemedySession.Server(user(config, settings)));
		return new RemedyConnector(config, new RemedySession.Pool(() -> new RemedySession.Server(user(config, settings)), settings.sessions()));
	}

	/**
	 * Create an AR server user of a configuration, not logged in.
	 */
	private static ARServerUser user(ConnectorConfig config, RemedySettings settings)
	{
		URI url = config.url();
		ARServerUser user = new ARServerUser();
		user.setServer(url.getHost());

        if (url.getPort() > 0) user.setPort(url.getPort());

        user.setUser(config.auth().username());
		user.setPassword(config.auth().password());

        if (settings.authString() != null) user.setAuthentication(settings.authString());
		if (settings.locale() != null) user.setLocale(settings.locale());
		if (settings.timeZone() != null) user.setTimeZone(settings.timeZone());

        user.setTimeoutNormal((int) Math.max(1, config.timeout().getSeconds()));

		return user;
	}

	/**
	 * Create a connector over a given session (tests).
	 *
	 * @param config  connector configuration
	 * @param session session
	 * @return new connector
	 */
	static RemedyConnector create(ConnectorConfig config, RemedySession session)
	{
		check(config);
		return new RemedyConnector(config, session);
	}

	private static void check(ConnectorConfig config)
	{
		Objects.requireNonNull(config, "config");

		if (!TYPE.equals(config.type()))
		{
			throw new ConnectorConfigException("Connector '" + config.name() + "' has type '" + config.type() + "', expected '" + TYPE + "'");
		}

		if (!SCHEME.equals(config.url().getScheme()) || config.url().getHost() == null)
		{
			throw new ConnectorConfigException("Connector '" + config.name() + "' needs a URL " + SCHEME + "://server[:port], not '" + config.url() + "'");
		}

		if (config.auth() == null || config.auth().type() != AuthConfig.Type.BASIC)
		{
			throw new ConnectorConfigException("Connector '" + config.name() + "' needs basic credentials (auth.type = basic) for the AR login");
		}
	}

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
		checkOpen();
		RemedyFormLoader.FormInfo form = form(name);

		CoreItem item = CoreItem.of(name);
		for (AttributeDefinition definition : form.type().attributes())
		{
			if (!RemedyFormLoader.FormInfo.isSystem(Integer.parseInt(definition.id())) && definition.type() != AttributeType.ATTACHMENT)
			{
				item.setAttribute(new Attribute(definition.name(), definition));
			}
		}

		return item;
	}

	@Override
	public ItemType describe(String name)
	{
		checkOpen();
		return form(name).type();
	}

	@Override
	public CoreItem read(ItemQuery select, String id)
	{
		checkOpen();
		String name = checkName(select.getName());
		RemedyFormLoader.FormInfo form = form(name);
		KeyConfig.Keys keys = keys(form, select.isWithKeys());
		int[] fields = fieldIds(form, select.getAttributes(), keys, select.isWithAttachments());

		try
		{
			Entry entry = call("read", name, true, () -> session.get(name, checkId(id), fields));

			CoreItem item = CoreItem.of(name);
			RemedyValues.load(item, id, entry, form, select.isWithAttachments() ? this::blob : null);
			if (keys != null) item.setKeys(keys.display(), keys.linked());

            return item;
		}
		catch (ItemNotFoundException e)
		{
			return null;
		}
	}

	@Override
	public ItemPage<CoreItem> search(ItemQuery query)
	{
		checkOpen();
		RemedyFormLoader.FormInfo form = form(checkName(query.getName()));
		return page(query, form, qualification(query), query.isWithTotal());
	}

	@Override
	public Stream<CoreItem> stream(ItemQuery query)
	{
		checkOpen();
		RemedyFormLoader.FormInfo form = form(checkName(query.getName()));
		String qualification = qualification(query);
		ItemQuery first = query.copy().offset(0).limit(config.pageSize());

		Spliterator<CoreItem> pages = new Spliterators.AbstractSpliterator<>(Long.MAX_VALUE, Spliterator.ORDERED | Spliterator.NONNULL)
		{
			private ItemQuery next = first;
			private Iterator<CoreItem> current;
			private boolean last;

			@Override
			public boolean tryAdvance(Consumer<? super CoreItem> action)
			{
				while (current == null || !current.hasNext())
				{
					if (last) return false;

					ItemPage<CoreItem> page = page(next, form, qualification, false);
					current = page.items().iterator();
					last = !page.hasNext();
					next = page.next();
				}

				action.accept(current.next());
				return true;
			}
		};

		return StreamSupport.stream(pages, false);
	}

	@Override
	public long count(ItemQuery query)
	{
		checkOpen();
		String name = checkName(query.getName());
		RemedyFormLoader.FormInfo form = form(name);
		String qualification = qualification(query);
		List<SortInfo> sorts = RemedyQualification.sort(new ArrayList<ItemQuery.Sort>(), form);
		OutputInteger matches = new OutputInteger(0);

		call("count", name, true, () -> session.list(name, qualification, 0, 1, sorts, new int[] { RemedyFormLoader.REQUEST_ID }, matches));
		log.debug("[{}] count {} [{}]: {}", config.name(), name, qualification, matches.longValue());
		return matches.longValue();
	}

	@Override
	public CoreItem create(CoreItem item)
	{
		checkOpen();
		String name = checkName(item.getName());
		RemedyFormLoader.FormInfo form = form(name);
		checkMandatory(item);

		List<Attribute> written = new ArrayList<>();
		for (Attribute attribute : item.getAttributes())
		{
			if ((attribute.getValue() != null || attribute.isModified()) && !isSystem(form, attribute.getName())) written.add(attribute);
		}

		Map<Integer, AttachmentAttribute> files = assign(item, form, new LinkedHashSet<Integer>());
		Entry entry = RemedyValues.entry(written, form);
		for (Map.Entry<Integer, AttachmentAttribute> file : files.entrySet()) entry.put(file.getKey(), RemedyValues.attachment(file.getValue()));

		String id = call("create", name, false, () -> session.create(name, entry));
		if (id == null || id.isEmpty()) throw new ConflictException("Entry created, but the server returned no entry id", details("create", name));
		log.debug("[{}] create {}: {}", config.name(), name, id);

		for (AttachmentAttribute file : files.values()) item.dropAttachment(file.getName());
		return reload(item, form, id, !files.isEmpty(), "create");
	}

	@Override
	public CoreItem update(CoreItem item)
	{
		checkOpen();
		String name = checkName(item.getName());

        if (item.getId() == null) throw new IllegalStateException("Cannot update item '" + name + "' without id");
		String id = checkId(item.getId());
		RemedyFormLoader.FormInfo form = form(name);

		List<Attribute> written = new ArrayList<>();
		for (Attribute attribute : item.getModifiedAttributes())
		{
			if (!isSystem(form, attribute.getName())) written.add(attribute);
		}

		Set<Integer> freed = new LinkedHashSet<>();
		for (AttachmentAttribute attachment : item.getAllAttachments())
		{
			Integer field = form.id(attachment.getAttachmentId() != null ? attachment.getAttachmentId() : "");
			if (attachment.isRemoved() && !attachment.isNew() && field != null) freed.add(field);
		}

		Map<Integer, AttachmentAttribute> files = assign(item, form, freed);
		if (written.isEmpty() && files.isEmpty() && freed.isEmpty()) return item;

		Entry entry = RemedyValues.entry(written, form);
		for (Integer field : freed) entry.put(field, new Value());
		for (Map.Entry<Integer, AttachmentAttribute> file : files.entrySet()) entry.put(file.getKey(), RemedyValues.attachment(file.getValue()));

		call("update", name, false, () -> {
			session.set(name, id, entry);
			return null;
		});

		boolean attachments = !files.isEmpty() || !freed.isEmpty() || !item.getAttachments().isEmpty();
		for (AttachmentAttribute file : files.values()) item.dropAttachment(file.getName());
		for (AttachmentAttribute attachment : new ArrayList<>(item.getAllAttachments()))
		{
			if (attachment.isRemoved()) item.dropAttachment(attachment.getName());
		}

		return reload(item, form, id, attachments, "update");
	}

	/**
	 * Merge an item on its keys in one call: the server updates the entry matching the keys or creates a new one
	 * (<code>mergeEntry</code>), without a search before and without reading the entry back: the item gets the id
	 * (when the server returns one) and its values are marked clean. On the Request ID alone (<code>$id</code> or
	 * <code>1</code>) it is the classic merge of AR: the id of the item is written to field 1, so that the entry keeps
	 * its Request ID (a copy between two servers). An item that does not come from the server writes its system values
	 * (Submitter, Create Date, Last Modified By, Modified Date) when it has them, so that a copy keeps them. Merge type, options and multi-match option from
	 * the settings <code>merge.type</code>, <code>merge.options</code> and <code>merge.multimatch</code>. An item with new attachments is merged by a search, then a create or an update
	 * (the free attachment fields of the entry must be known). A new attachment named after an attachment field of the
	 * form goes to that field, the others to the free attachment fields.
	 *
	 * @param item          item with the key values
	 * @param keyAttributes attributes identifying the entry
	 * @return the item, with the id of the entry
	 */
	@Override
	public CoreItem merge(CoreItem item, String... keyAttributes)
	{
		return merge(item, settings.mergeType(), settings.multimatch(), keyAttributes);
	}

	/**
	 * Merge an item on its keys with the options of this call: <code>type</code> (dupmerge, dupoverwrite, duperror,
	 * dupnewid or the AR number), <code>options</code> (norequired, nopattern, noworkflow) and <code>multimatch</code>
	 * (nothing, first, all); an option not given keeps the <code>merge.*</code> setting of the connector.
	 *
	 * @param item          item with the key values
	 * @param options       merge options by name
	 * @param keyAttributes attributes identifying the entry
	 * @return the item, with the id of the entry
	 * @throws IllegalArgumentException for an unknown option or value
	 */
	@Override
	public CoreItem mergeWith(CoreItem item, Map<String, String> options, String... keyAttributes)
	{
		Map<String, String> values = new java.util.HashMap<>();

        for (String key : List.of("type", "options", "multimatch")) values.put(key, config.extra().get("merge." + key));

        for (Map.Entry<String, String> option : options.entrySet())
		{
			if (!values.containsKey(option.getKey())) throw new IllegalArgumentException("Unknown merge option '" + option.getKey() + "' (type, options, multimatch)");
			if (option.getValue() != null) values.put(option.getKey(), option.getValue());
		}

		int mergeType = RemedySettings.mergeType(values.get("type"), values.get("options"));

        return merge(item, mergeType, RemedySettings.multimatch(values.get("multimatch")), keyAttributes);
	}

	private CoreItem merge(CoreItem item, int mergeType, int multimatch, String... keyAttributes)
	{
		checkOpen();

		if (keyAttributes.length == 0) throw new IllegalArgumentException("Merge requires at least one key attribute");

		// on the Request ID alone: the classic merge of AR (no qualification), the entry keeps its Request ID, as in AREasy
		boolean byId = keyAttributes.length == 1 && isRequestId(keyAttributes[0]);
		if (byId && (item.getId() == null || item.getId().isEmpty())) throw new IllegalArgumentException("A merge on the Request ID needs the id of the item");

		Criteria condition = null;
		if (!byId)
		{
			List<Criteria> keys = new ArrayList<>();
			for (String key : keyAttributes) keys.add(Criteria.eq(key, item.get(key)));
			condition = Criteria.and(keys.toArray(new Criteria[0]));
		}

		String name = checkName(item.getName());
		RemedyFormLoader.FormInfo form = form(name);

		// new attachments named after an attachment field go in the same call; others need the free fields of the entry
		Map<Integer, AttachmentAttribute> files = new LinkedHashMap<>();
		for (AttachmentAttribute attachment : item.getAllAttachments())
		{
			if (!attachment.isNew() || attachment.isRemoved()) continue;

			Integer field = form.id(attachment.getName());
			if (field == null || !form.attachmentFields().contains(field) || files.containsKey(field))
			{
				if (byId) throw new IllegalArgumentException("Attachment '" + attachment.getFileName() + "': a merge on the Request ID needs attachments named after an attachment field");
				return mergeBySearch(item, condition, keyAttributes);
			}
			files.put(field, attachment);
		}

		List<Attribute> written = new ArrayList<>();
		for (Attribute attribute : item.getAttributes())
		{
			if ((attribute.getValue() != null || attribute.isModified()) && !isSystem(form, attribute.getName())) written.add(attribute);
		}

		Entry entry = RemedyValues.entry(written, form);
		for (Map.Entry<Integer, AttachmentAttribute> file : files.entrySet()) entry.put(file.getKey(), RemedyValues.attachment(file.getValue()));
		if (byId) entry.put(RemedyFormLoader.REQUEST_ID, new Value(item.getId()));
		if (!item.exists()) systemValues(item, entry);

		String qualification = byId ? null : RemedyQualification.criteria(condition);
		String id = call("merge", name, false, () -> session.merge(name, entry, qualification, mergeType, multimatch));
		log.debug("[{}] merge {} on {} (type {}, multimatch {}): {}", config.name(), name, List.of(keyAttributes), mergeType, multimatch, id);

		for (AttachmentAttribute file : files.values()) item.dropAttachment(file.getName());

		// the server may return no id for an entry it updated (as handled in AREasy): the item keeps its own
		String merged = id != null && !id.isEmpty() ? id : item.getId();
		if (merged != null) item.setSystemFields(merged, item.getCreatedOn(), item.getCreatedBy(), item.getModifiedOn(), item.getModifiedBy(), null, null);
		item.markClean();

		return item;
	}

	/**
	 * The system values given with an item that does not come from the server (a copy from another server): Submitter,
	 * Create Date, Last Modified By and Modified Date go into the <code>mergeEntry</code> call, which keeps them, as in
	 * AREasy (issue #5).
	 */
	private static void systemValues(CoreItem item, Entry entry)
	{
		if (item.getCreatedBy() != null) entry.put(RemedyFormLoader.SUBMITTER, new Value(item.getCreatedBy()));
		if (item.getCreatedOn() != null) entry.put(RemedyFormLoader.CREATE_DATE, new Value(new Timestamp(item.getCreatedOn().getEpochSecond())));
		if (item.getModifiedBy() != null) entry.put(RemedyFormLoader.LAST_MODIFIED_BY, new Value(item.getModifiedBy()));
		if (item.getModifiedOn() != null) entry.put(RemedyFormLoader.MODIFIED_DATE, new Value(new Timestamp(item.getModifiedOn().getEpochSecond())));
	}

	private static boolean isRequestId(String key)
	{
		return SysAttr.fromAttribute(key) == SysAttr.ID || String.valueOf(RemedyFormLoader.REQUEST_ID).equals(key);
	}

	private CoreItem mergeBySearch(CoreItem item, Criteria condition, String... keyAttributes)
	{
		List<CoreItem> found = search(ItemQuery.of(item.getName()).where(condition).select().limit(2)).items();

		log.debug("[{}] merge {} on {} by a search: {} match(es)", config.name(), item.getName(), List.of(keyAttributes), found.size());
		if (found.isEmpty()) return create(item);

        if (found.size() > 1)
		{
			throw new ConflictException("More than one entry matches the merge keys " + List.of(keyAttributes), details("merge", item.getName()));
		}

		CoreItem existing = found.get(0);
		item.setSystemFields(existing.getId(), existing.getCreatedOn(), existing.getCreatedBy(), existing.getModifiedOn(), existing.getModifiedBy(), null, null);

		return update(item);
	}

	/**
	 * Update an item only if it still matches a condition. Not atomic: the condition is checked by a search, the
	 * entry is written, then the written values are read back; a concurrent change of the same values in between
	 * gives a {@link ConflictException}, a concurrent change of other values is not detected (AR has no version).
	 * Diary fields are not compared (a write appends to them).
	 *
	 * @param item      item with id and modified attributes
	 * @param condition condition the entry must match
	 * @return the updated item, <code>null</code> if the condition does not hold
	 */
	@Override
	public CoreItem updateIf(CoreItem item, Criteria condition)
	{
		checkOpen();

		Objects.requireNonNull(condition, "condition");
		String name = item.getName();

        if (item.getId() == null) throw new IllegalStateException("Cannot update item '" + name + "' without id");
		RemedyFormLoader.FormInfo form = form(checkName(name));

		ItemQuery precheck = ItemQuery.of(name).where(Criteria.and(Criteria.eq(SysAttr.ID.attribute(), item.getId()), condition));
		if (search(precheck.select().limit(1)).items().isEmpty()) return null;

		Map<String, Object> written = new LinkedHashMap<>();
		for (Attribute attribute : item.getModifiedAttributes())
		{
			Integer id = form.id(attribute.getName());
			if (id == null || form.dataType(id) == Constants.AR_DATA_TYPE_DIARY) continue;
			written.put(attribute.getName(), RemedyValues.java(RemedyValues.value(attribute.getName(), attribute.getValue(), form, id), form, id));
		}

		update(item);

		for (Map.Entry<String, Object> value : written.entrySet())
		{
			Attribute actual = item.getAttribute(value.getKey());
			if (!Objects.equals(value.getValue(), actual != null ? actual.getValue() : null))
			{
				throw new ConflictException("Attribute '" + value.getKey() + "' was overwritten by a concurrent update",
						details("updateIf", name), null, null, null);
			}
		}

		return item;
	}

	@Override
	public void delete(String name, String id)
	{
		checkOpen();

		String form = checkName(name);
		String entry = checkId(id);

        call("delete", form, true, () ->
        {
			session.delete(form, entry);
			return null;
		});
	}

	/**
	 * Get the server information of the AR System server (<code>getServerInfo</code>): version, server name, host,
	 * operating system, directory, database type, version and name, language. The database password is never read.
	 *
	 * @return server information
	 */
	@Override
	public SMEasy.ServerInfo info()
	{
		checkOpen();

		Map<Integer, Value> values = call("info", null, true, () -> session.serverInfo(SERVER_INFO.keySet().stream().mapToInt(Integer::intValue).toArray()));

		Map<String, String> details = new LinkedHashMap<>();
		for (Map.Entry<Integer, String> entry : SERVER_INFO.entrySet())
		{
			Value value = values.get(entry.getKey());
			if (value != null && value.getValue() != null) details.put(entry.getValue(), String.valueOf(value.getValue()).trim());
		}

		return new SMEasy.ServerInfo("AR System", details.get("version"), null, details.get("db_type"), details.get("db_version"), details);
	}

	/**
	 * Get the packing lists of the server (packages).
	 *
	 * @param filter text the names contain (case-insensitive), <code>null</code> for all
	 * @return packing lists, sorted by name (identifier = name)
	 */
	@Override
	public List<PackageSupport.Package> packages(String filter)
	{
		checkOpen();

		List<String> names = new ArrayList<>(call("packages", null, true, session::packingLists));
		Collections.sort(names, String.CASE_INSENSITIVE_ORDER);

		String wanted = filter != null ? filter.trim().toLowerCase(Locale.ROOT) : "";
		List<PackageSupport.Package> packages = new ArrayList<>();
		for (String name : names)
		{
			if (wanted.isEmpty() || name.toLowerCase(Locale.ROOT).contains(wanted)) packages.add(new PackageSupport.Package(name, name, null, null, null));
		}
		return packages;
	}

	/**
	 * Export a packing list: the definitions of the objects it references and the packing list itself, in one AR
	 * XML definition file.
	 *
	 * @param name name of the packing list
	 * @param out  stream receiving the XML
	 * @return number of objects exported, the packing list not counted
	 */
	@Override
	public int exportPackage(String name, OutputStream out)
	{
		checkOpen();

		List<StructItemInfo> items = call("export", name, true, () -> session.packingList(name));
		byte[] xml = call("export", name, true, () -> session.exportDef(items));

		try
		{
			out.write(xml);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException("Cannot write the definitions of " + name + ": " + e.getMessage(), e);
		}
		log.info("[{}] packing list '{}' exported: {} object(s)", config.name(), name, items.size() - 1);
		return items.size() - 1;
	}

	/**
	 * Close the connector and log out the AR session.
	 */
	@Override
	public void close()
	{
		if (!closed) log.info("Connector '{}' ({}) closed", config.name(), TYPE);
		closed = true;
		session.close();
	}

	@Override
	public String toString()
	{
		return getClass().getSimpleName() + "[" + TYPE + ":" + config.name() + ", " + config.url() + "]";
	}

	private void checkOpen()
	{
		if (closed) throw new IllegalStateException("Connector '" + config.name() + "' is closed");
	}

	private ErrorDetails details(String operation, String form)
	{
		return ErrorDetails.builder().connectorType(TYPE).connectorName(config.name()).operation(operation).itemType(form).build();
	}

	/**
	 * Run a call of the AR Java API, mapping its errors; safe calls are retried when the error is retryable.
	 */
	private <T> T call(String operation, String form, boolean safe, ArCall<T> call)
	{
		RetryPolicy policy = config.retry();
		int maxAttempts = safe ? policy.maxAttempts() : 1;
		Duration backoff = policy.initialBackoff();

		for (int attempt = 1; ; attempt++)
		{
			long start = System.nanoTime();
			try
			{
				T result = call.run();
				log.debug("[{}] {} {}: {} ms", config.name(), operation, form != null ? form : "", (System.nanoTime() - start) / 1000000);
				return result;
			}
			catch (ARException e)
			{
				SMEasyException failure = errors.map(e, operation, form);
				log.debug("[{}] {} {}: attempt {} failed ({})", config.name(), operation, form != null ? form : "", attempt, failure.getMessage());

                if (!failure.isRetryable() || attempt >= maxAttempts) throw failure;

				try
				{
					Thread.sleep(backoff.toMillis());
				}
				catch (InterruptedException interrupted)
				{
					Thread.currentThread().interrupt();
					throw failure;
				}

				backoff = Duration.ofMillis((long) (backoff.toMillis() * policy.multiplier()));
			}
		}
	}

	private byte[] blob(String form, String id, int fieldId)
	{
		return call("download", form, true, () -> session.blob(form, id, fieldId));
	}

	/**
	 * Get the keys of a form when they are asked for or configured: display field from the configured candidates
	 * (<code>keys.display</code>), linked keys <code>instance</code> (field 179) and <code>record</code> (field 379)
	 * unless configured (<code>keys.linked</code>); fields the form does not have are left out.
	 */
	private KeyConfig.Keys keys(RemedyFormLoader.FormInfo form, boolean wanted)
	{
		if (!wanted && !keyConfig.configured()) return null;

		return keyConfig.resolve(form.type(), null, LINKED_KEYS);
	}

	private RemedyFormLoader.FormInfo form(String name)
	{
		RemedyFormLoader.FormInfo form = forms.get(checkName(name));

		if (form == null)
		{
			form = RemedyFormLoader.parse(name, call("describe", name, true, () -> session.fields(name)));
			forms.put(name, form);
		}

		return form;
	}

	private static String qualification(ItemQuery query)
	{
		String nativeQuery = query.getNativeQuery();
		if (nativeQuery != null) return nativeQuery.trim().isEmpty() ? null : nativeQuery;

		return RemedyQualification.criteria(query.getCriteria());
	}

	private ItemPage<CoreItem> page(ItemQuery query, RemedyFormLoader.FormInfo form, String qualification, boolean withTotal)
	{
		String name = query.getName();
		if (query.getLimit() > config.maxPageSize())
		{
			throw new IllegalArgumentException("Limit " + query.getLimit() + " exceeds the maximum page size " + config.maxPageSize());
		}

		List<SortInfo> sorts = RemedyQualification.sort(query.getSorts(), form);
		KeyConfig.Keys keys = keys(form, query.isWithKeys());

        int[] fields = fieldIds(form, query.getAttributes(), keys, query.isWithAttachments());
		OutputInteger matches = withTotal ? new OutputInteger(0) : null;

		List<Entry> entries = call("search", name, true, () -> session.list(name, qualification, query.getOffset(), query.getLimit(), sorts, fields, matches));

		List<CoreItem> items = new ArrayList<>();
		for (Entry entry : entries)
		{
			CoreItem item = CoreItem.of(name);
			RemedyValues.load(item, id(entry), entry, form, query.isWithAttachments() ? this::blob : null);

            if (keys != null) item.setKeys(keys.display(), keys.linked());
			items.add(item);
		}

		return new ItemPage<>(items, query, matches != null ? matches.longValue() : null);
	}

	private int[] fieldIds(RemedyFormLoader.FormInfo form, List<String> attributes, KeyConfig.Keys keys, boolean attachments)
	{
		if (attributes == null) return form.allIds(attachments);

		Set<Integer> fields = new LinkedHashSet<>();
		for (int id : RemedyFormLoader.SYSTEM_IDS)
		{
			if (id == RemedyFormLoader.REQUEST_ID || form.fields().containsKey(id)) fields.add(id);
		}

        if (keys != null)
		{
			for (String attribute : keys.attributes()) fields.add(form.id(attribute));
		}

		for (String attribute : attributes) fields.add(RemedyQualification.fieldId(attribute, form));

        if (attachments) fields.addAll(form.attachmentFields());

		return fields.stream().mapToInt(Integer::intValue).toArray();
	}

	private CoreItem reload(CoreItem item, RemedyFormLoader.FormInfo form, String id, boolean attachments, String operation)
	{
		String name = item.getName();
		Entry entry = call(operation, name, true, () -> session.get(name, id, form.allIds(attachments)));
		RemedyValues.load(item, id, entry, form, attachments ? this::blob : null);
		KeyConfig.Keys keys = keys(form, false);

        if (keys != null) item.setKeys(keys.display(), keys.linked());

		return item;
	}

	private Map<Integer, AttachmentAttribute> assign(CoreItem item, RemedyFormLoader.FormInfo form, Set<Integer> freed)
	{
		List<AttachmentAttribute> added = new ArrayList<>();
		for (AttachmentAttribute attachment : item.getAllAttachments())
		{
			if (attachment.isNew() && !attachment.isRemoved()) added.add(attachment);
		}

		Map<Integer, AttachmentAttribute> files = new LinkedHashMap<>();
		if (added.isEmpty()) return files;

		// an attachment named after an attachment field of the form goes to that field (e.g. a copy between two servers)
		for (Iterator<AttachmentAttribute> named = added.iterator(); named.hasNext(); )
		{
			AttachmentAttribute attachment = named.next();
			Integer field = form.id(attachment.getName());
			if (field != null && form.attachmentFields().contains(field) && !files.containsKey(field))
			{
				files.put(field, attachment);
				named.remove();
			}
		}
		if (added.isEmpty()) return files;

		Set<Integer> occupied = new LinkedHashSet<>(files.keySet());
		if (item.getId() != null && !form.attachmentFields().isEmpty())
		{
			String name = item.getName();
			String id = item.getId();
			int[] fields = form.attachmentFields().stream().mapToInt(Integer::intValue).toArray();
			Entry entry = call("update", name, true, () -> session.get(name, id, fields));

			for (Integer field : form.attachmentFields())
			{
				Value value = entry.get(field);
				if (value != null && value.getValue() != null && !freed.contains(field)) occupied.add(field);
			}
		}

		Iterator<AttachmentAttribute> next = added.iterator();
		for (Integer field : form.attachmentFields())
		{
			if (!next.hasNext()) break;
			if (!occupied.contains(field)) files.put(field, next.next());
		}

		if (next.hasNext())
		{
			throw new ValidationException("No free attachment field on form '" + item.getName() + "' (" + form.attachmentFields().size() + " fields)",
					details(item.getId() != null ? "update" : "create", item.getName()),
					List.of(new FieldError(null, FieldError.Reason.POLICY, "No free attachment field")));
		}

		return files;
	}

	private void checkMandatory(CoreItem item)
	{
		List<FieldError> errors = new ArrayList<>();
		for (Attribute attribute : item.getAttributes())
		{
			Object value = attribute.getValue();
			if (attribute.isMandatory() && !attribute.isReadOnly() && (value == null || "".equals(value)))
			{
				errors.add(new FieldError(attribute.getName(), FieldError.Reason.MANDATORY, "Mandatory attribute '" + attribute.getName() + "' has no value"));
			}
		}

		if (!errors.isEmpty()) throw new ValidationException("Mandatory attributes missing", details("create", item.getName()), errors);
	}

	private static boolean isSystem(RemedyFormLoader.FormInfo form, String attribute)
	{
		Integer id = form.id(attribute);
		return id != null && RemedyFormLoader.FormInfo.isSystem(id);
	}

	private static String id(Entry entry)
	{
		String id = entry.getEntryId();
		if (id != null && !id.isEmpty()) return id;

		Value value = entry.get(RemedyFormLoader.REQUEST_ID);
		return value != null && value.getValue() != null ? String.valueOf(value.getValue()) : null;
	}

	private static String checkId(String id)
	{
		if (id == null || id.trim().isEmpty()) throw new ValidationException("Invalid entry id '" + id + "'", List.of());
		return id;
	}

	private static String checkName(String name)
	{
		if (name == null || name.trim().isEmpty()) throw new ValidationException("Invalid form name '" + name + "'", List.of());
		return name;
	}

	/**
	 * A call of the AR Java API.
	 *
	 * @param <T> result type
	 */
	@FunctionalInterface
	private interface ArCall<T>
	{
		T run() throws ARException;
	}
}
