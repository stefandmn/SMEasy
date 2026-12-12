package org.smeasy.helix;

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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.smeasy.core.api.SMEasy;
import org.smeasy.core.api.config.AuthConfig;
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.config.KeyConfig;
import org.smeasy.core.api.exception.ConflictException;
import org.smeasy.core.api.exception.FieldError;
import org.smeasy.core.api.exception.ItemNotFoundException;
import org.smeasy.core.api.exception.ItemTypeNotFoundException;
import org.smeasy.core.api.exception.NotSupportedException;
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
import org.smeasy.core.http.HttpCall;
import org.smeasy.core.http.HttpConnector;
import org.smeasy.core.http.HttpResult;
import org.smeasy.core.http.auth.AuthProviders;
import org.smeasy.core.http.auth.BearerAuthProvider;
import org.smeasy.core.http.auth.InMemoryTokenStore;
import org.smeasy.core.spi.TokenStore;
import org.smeasy.helix.impl.HelixEntries;
import org.smeasy.helix.impl.HelixErrorMapper;
import org.smeasy.helix.impl.HelixFormLoader;
import org.smeasy.helix.impl.HelixJwtTokenProvider;
import org.smeasy.helix.impl.HelixQualification;
import org.smeasy.helix.impl.HelixSettings;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Connector to BMC Helix ITSM / Remedy AR System, over the AR REST API (<code>/api/arsys/v1/entry</code>,
 * <code>/api/arsys/v1.0/fields</code>) with AR-JWT authentication. Thread-safe; create it once and close it when no
 * longer needed (closing logs out the AR session).
 * <pre>
 * HelixConnector helix = HelixConnector.create(ConnectorConfig.builder()
 *         .name("itsm").type("helix").url("https://&lt;server&gt;:8443")
 *         .auth(AuthConfig.basic(user, password))
 *         .build());
 * </pre>
 * Item names are form names (e.g. <code>HPD:Help Desk</code>), attribute names are field names, the item id is the
 * Request ID (field 1). Adapter settings are read from {@link ConnectorConfig#extra()}, see {@link HelixSettings}.
 * <p>
 * <b>Written from the public AR REST documentation, not yet verified on a server</b>; the assumptions are listed in
 * the internal classes ("to verify"). Notes:
 * <ul>
 * 	<li>authentication: <code>auth.type = basic</code> (user name and password for the AR-JWT login,
 * 	<code>Authorization: AR-JWT</code>), or OAuth 2.0 with a token from BMC Helix SSO (<code>auth.type =
 * 	oauth_client_credentials</code> or <code>oauth_password</code>, <code>token.url = https://&lt;sso&gt;/rsso/oauth2/token</code>,
 * 	<code>Authorization: Bearer</code>); writes also send <code>X-Requested-By: XMLHttpRequest</code>;</li>
 * 	<li>the metadata of a form is loaded (and cached) on first use: core field names, attachment fields;</li>
 * 	<li>the API returns no version: {@link CoreItem#getVersion()} is <code>null</code>, <code>$version</code> cannot
 * 	be queried;</li>
 * 	<li>the API returns no total: {@link #count} and {@link ItemQuery#withTotal()} page through the entry ids;</li>
 * 	<li>display values are not requested separately (selection fields already carry their name);</li>
 * 	<li>attachments are attachment fields: a new attachment goes to the first free attachment field of the form and
 * 	is written in the same request as the entry; a create or update is followed by a read of the entry;</li>
 * 	<li>{@link #merge} and {@link #updateIf} are not atomic (search, then write, then check).</li>
 * </ul>
 */
public final class HelixConnector extends HttpConnector
{
	private static final Logger log = LoggerFactory.getLogger(HelixConnector.class);

	/** Connector type. */
	public static final String TYPE = "helix";

	private static final String ENTRY = "/api/arsys/v1/entry/";

	/** System configuration query of the platform (Server information of Innovation Studio), same host as the AR REST API. */
	private static final String SYSTEM_CONFIGURATION = "/api/rx/application/systemconfiguration/query";

	/** Values asked from the system configuration: only those of the server information. */
	private static final List<String> SYSTEM_IDENTIFIERS = List.of("VERSION", "DB_TYPE", "DB_VERSION");

	/** Default linked keys of the AR forms: Instance ID (field 179) and Record ID (field 379). */
	private static final Map<String, String> LINKED_KEYS = new LinkedHashMap<>();

	static
	{
		LINKED_KEYS.put("instance", "179");
		LINKED_KEYS.put("record", "379");
	}

	/** Header required by the AR REST API on writes with an OAuth bearer token (sent with AR-JWT too). */
	private static final String REQUESTED_BY = "X-Requested-By";
	private static final String XML_HTTP_REQUEST = "XMLHttpRequest";

	private final HelixSettings settings;
	private final KeyConfig keyConfig;
	private final HelixJwtTokenProvider jwt;
	private final HelixFormLoader loader;
	private final HelixEntries.Downloads downloads;
	private final Map<String, HelixFormLoader.FormInfo> forms = new ConcurrentHashMap<>();

	private HelixConnector(ConnectorConfig config, TokenStore tokenStore, AtomicReference<HelixJwtTokenProvider> jwt)
	{
		super(TYPE, config, new HelixErrorMapper(config.name()), anonymous -> {
			// OAuth 2.0 (Helix SSO): bearer token from token.url; otherwise AR-JWT login with user name and password
			if (config.auth() != null && config.auth().type() != AuthConfig.Type.BASIC) return AuthProviders.create(config, anonymous, null, tokenStore);

			jwt.set(new HelixJwtTokenProvider(anonymous, config, HelixSettings.from(config),
					tokenStore != null ? tokenStore : new InMemoryTokenStore()));
			return new BearerAuthProvider(jwt.get());
		});

		this.settings = HelixSettings.from(config);
		this.keyConfig = KeyConfig.from(config);
		this.jwt = jwt.get();
		this.loader = new HelixFormLoader(transport());
		this.downloads = HelixEntries.downloads(transport());
	}

	/**
	 * Create a connector; tokens (AR-JWT or OAuth) are kept in memory.
	 *
	 * @param config connector configuration, of type {@value #TYPE}
	 * @return new connector
	 */
	public static HelixConnector create(ConnectorConfig config)
	{
		return create(config, null);
	}

	/**
	 * Create a connector with a token store (e.g. shared by the nodes of a cluster).
	 *
	 * @param config     connector configuration, of type {@value #TYPE}
	 * @param tokenStore token store, <code>null</code> to keep tokens in memory
	 * @return new connector
	 */
	public static HelixConnector create(ConnectorConfig config, TokenStore tokenStore)
	{
		return new HelixConnector(config, tokenStore, new AtomicReference<>());
	}

	@Override
	public CoreItem newItem(String name)
	{
		checkOpen();
		HelixFormLoader.FormInfo form = form(name);

		CoreItem item = CoreItem.of(name);

		for (AttributeDefinition definition : form.type().attributes())
		{
			if (!form.isSystem(definition.name()) && definition.type() != AttributeType.ATTACHMENT)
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
		HelixFormLoader.FormInfo form = form(name);

		try
		{
			KeyConfig.Keys keys = keys(form, select.isWithKeys());
			JsonNode entry = transport().execute(fields(transport().call("GET", entryPath(name, id)), form, select.getAttributes(), keys,
					select.isWithAttachments()).context("read", name).build()).json();

			CoreItem item = CoreItem.of(name);
			HelixEntries.load(item, entry, form, select.isWithAttachments() ? downloads : null);

            if (keys != null) item.setKeys(keys.display(), keys.linked());

			log.debug("[{}] read {} {}: found", name(), name, id);
            return item;
		}
		catch (ItemNotFoundException e)
		{
			log.debug("[{}] read {} {}: not found", name(), name, id);
			return null;
		}
	}

	@Override
	public ItemPage<CoreItem> search(ItemQuery query)
	{
		checkOpen();
		HelixFormLoader.FormInfo form = form(checkName(query.getName()));
		String qualification = qualification(query, form);

		ItemPage<CoreItem> page = page(query, form, qualification);
		if (!query.isWithTotal()) return page;

		return new ItemPage<>(page.items(), query, count(form, qualification));
	}

	@Override
	public Stream<CoreItem> stream(ItemQuery query)
	{
		checkOpen();
		HelixFormLoader.FormInfo form = form(checkName(query.getName()));
		String qualification = qualification(query, form);
		ItemQuery first = query.copy().offset(0).limit(config().pageSize());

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

					ItemPage<CoreItem> page = page(next, form, qualification);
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
		HelixFormLoader.FormInfo form = form(checkName(query.getName()));
		return count(form, qualification(query, form));
	}

	@Override
	public CoreItem create(CoreItem item)
	{
		checkOpen();
		String name = checkName(item.getName());
		HelixFormLoader.FormInfo form = form(name);
		checkMandatory(item);

		List<Attribute> written = new ArrayList<>();
		for (Attribute attribute : item.getAttributes())
		{
			if ((attribute.getValue() != null || attribute.isModified()) && !form.isSystem(attribute.getName())) written.add(attribute);
		}

		Map<String, AttachmentAttribute> files = assign(item, form, new LinkedHashSet<String>());
		ObjectNode values = HelixEntries.values(written);
		for (Map.Entry<String, AttachmentAttribute> file : files.entrySet()) values.put(file.getKey(), file.getValue().getFileName());

		HttpResult result = transport().execute(transport().call("POST", ENTRY + HelixEntries.segment(name))
				.header(REQUESTED_BY, XML_HTTP_REQUEST)
				.body(HelixEntries.body(values, files))
				.context("create", name)
				.build());

		String id = HelixEntries.lastSegment(result.header("Location").orElse(null));
		if (id == null && result.body().length > 0) id = HelixEntries.id(result.json(), form);
		if (id == null) throw new ConflictException("Entry created, but the server returned no entry id", details("create", name).build());

		for (AttachmentAttribute file : files.values()) item.dropAttachment(file.getName());
		log.debug("[{}] create {}: {} ({} field(s))", name(), name, id, written.size());

        return reload(item, form, id, !files.isEmpty(), "create");
	}

	@Override
	public CoreItem update(CoreItem item)
	{
		checkOpen();
		String name = checkName(item.getName());
		if (item.getId() == null) throw new IllegalStateException("Cannot update item '" + name + "' without id");
		HelixFormLoader.FormInfo form = form(name);

		List<Attribute> written = new ArrayList<>();
		for (Attribute attribute : item.getModifiedAttributes())
		{
			if (!form.isSystem(attribute.getName())) written.add(attribute);
		}

		Set<String> freed = new LinkedHashSet<>();
		for (AttachmentAttribute attachment : item.getAllAttachments())
		{
			if (attachment.isRemoved() && !attachment.isNew()) freed.add(attachment.getAttachmentId());
		}

		Map<String, AttachmentAttribute> files = assign(item, form, freed);
		if (written.isEmpty() && files.isEmpty() && freed.isEmpty()) return item;

		log.debug("[{}] update {} {}: {} field(s)", name(), name, item.getId(), written.size());
		ObjectNode values = HelixEntries.values(written);
		for (String field : freed) values.putNull(field);
		for (Map.Entry<String, AttachmentAttribute> file : files.entrySet()) values.put(file.getKey(), file.getValue().getFileName());

		transport().execute(transport().call("PUT", entryPath(name, item.getId()))
				.header(REQUESTED_BY, XML_HTTP_REQUEST)
				.body(HelixEntries.body(values, files))
				.context("update", name)
				.build());

		boolean attachments = !files.isEmpty() || !freed.isEmpty() || !item.getAttachments().isEmpty();
		for (AttachmentAttribute file : files.values()) item.dropAttachment(file.getName());
		for (AttachmentAttribute attachment : new ArrayList<>(item.getAllAttachments()))
		{
			if (attachment.isRemoved()) item.dropAttachment(attachment.getName());
		}

		return reload(item, form, item.getId(), attachments, "update");
	}

	@Override
	public CoreItem merge(CoreItem item, String... keyAttributes)
	{
		checkOpen();
		if (keyAttributes.length == 0) throw new IllegalArgumentException("Merge requires at least one key attribute");

		List<Criteria> keys = new ArrayList<>();
		for (String key : keyAttributes) keys.add(Criteria.eq(key, item.get(key)));

		List<CoreItem> found = search(ItemQuery.of(item.getName()).where(Criteria.and(keys.toArray(new Criteria[0]))).select().limit(2)).items();
		log.debug("[{}] merge {} on {}: {} match(es)", name(), item.getName(), List.of(keyAttributes), found.size());
		if (found.isEmpty()) return create(item);
		if (found.size() > 1)
		{
			throw new ConflictException("More than one entry matches the merge keys " + List.of(keyAttributes), details("merge", item.getName()).build());
		}

		CoreItem existing = found.get(0);
		item.setSystemFields(existing.getId(), existing.getCreatedOn(), existing.getCreatedBy(), existing.getModifiedOn(),
				existing.getModifiedBy(), null, null);

		return update(item);
	}

	/**
	 * Update an item only if it still matches a condition. Not atomic: the condition is checked by a search, the
	 * entry is written, then the written values are read back; a concurrent change of the same values in between
	 * gives a {@link ConflictException}, a concurrent change of other values is not detected (AR has no version).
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

		ItemQuery precheck = ItemQuery.of(name).where(Criteria.and(Criteria.eq(SysAttr.ID.attribute(), item.getId()), condition));
		if (search(precheck.select().limit(1)).items().isEmpty()) return null;

		Map<String, String> written = new LinkedHashMap<>();
		for (Attribute attribute : item.getModifiedAttributes())
		{
			written.put(attribute.getName(), HelixEntries.raw(HelixEntries.encode(attribute.getName(), attribute.getValue())));
		}

		update(item);

		for (Map.Entry<String, String> value : written.entrySet())
		{
			String actual = item.getRaw(value.getKey());
			if (!Objects.equals(value.getValue(), actual))
			{
				throw new ConflictException("Attribute '" + value.getKey() + "' was overwritten by a concurrent update",
						details("updateIf", name).build(), null, null, null);
			}
		}

		return item;
	}

	@Override
	public void delete(String name, String id)
	{
		checkOpen();
		transport().execute(transport().call("DELETE", entryPath(checkName(name), id)).header(REQUESTED_BY, XML_HTTP_REQUEST).context("delete", name).build());
		log.debug("[{}] delete {} {}", name(), name, id);
	}

	/**
	 * Get the server information. The AR REST API has no server information endpoint: the values are read first from
	 * the system configuration query of the platform (<code>/api/rx/application/systemconfiguration/query</code>, the
	 * one used by the Server information page of Innovation Studio, same host and session); when it does not answer,
	 * the settings of the AR server are read from the centralized configuration form (default <code>AR System
	 * Configuration Component Setting</code>, fields <code>Setting Name</code> / <code>Setting Value</code>,
	 * qualification <code>'Component Type' = "com.bmc.arsys.server"</code>; settings <code>info.form</code>,
	 * <code>info.name</code>, <code>info.value</code>, <code>info.q</code>). Settings whose name contains
	 * <code>password</code> are left out. Verified on a Helix demo server (2026-12-12).
	 *
	 * @return server information
	 * @throws NotSupportedException if neither source is available
	 */
	@Override
	public SMEasy.ServerInfo info()
	{
		checkOpen();
		SMEasy.ServerInfo system = system();
		if (system != null) return system;

		Map<String, String> extra = config().extra();
		String form = extra.getOrDefault("info.form", "AR System Configuration Component Setting");
		String name = extra.getOrDefault("info.name", "Setting Name");
		String value = extra.getOrDefault("info.value", "Setting Value");

		JsonNode entries;
		try
		{
			entries = transport().execute(transport().call("GET", ENTRY + HelixEntries.segment(form))
					.query("q", extra.getOrDefault("info.q", "'Component Type' = \"com.bmc.arsys.server\""))
					.query("fields", "values(" + name + "," + value + ")")
					.query("limit", 1000)
					.context("info", form)
					.build()).json().path("entries");
		}
		catch (ItemTypeNotFoundException e)
		{
			throw new NotSupportedException("No server information: form '" + form + "' not found (setting info.form)", details("info", form).build(), e);
		}
		catch (ValidationException e)
		{
			// another version of the form (other fields): the product only, not an error for the caller
			log.warn("[{}] info: the settings of {} cannot be read ({}); check info.form / info.name / info.value", name(), form, e.getMessage());
			return new SMEasy.ServerInfo("AR System (BMC Helix)", null, null, null, null, Map.of());
		}

		Map<String, String> settings = new LinkedHashMap<>();
		for (JsonNode entry : entries)
		{
			String key = HelixEntries.raw(entry.path("values").get(name));
			if (key != null && !key.toLowerCase(java.util.Locale.ROOT).contains("password"))
			{
				settings.put(key, HelixEntries.raw(entry.path("values").get(value)));
			}
		}

		log.debug("[{}] info: {} setting(s) of {}", name(), settings.size(), form);
		String version = settings.get("Server-Version");
		return new SMEasy.ServerInfo("AR System (BMC Helix)", version != null ? version : version(), null, settings.get("Db-Type"), null, settings);
	}

	/**
	 * The server information from the system configuration query of the platform: <code>VERSION</code> is
	 * "release build" (verified 2026-12-12: <code>26.3.00 202609161039</code>), the database from <code>DB_TYPE</code> /
	 * <code>DB_VERSION</code>; the values read go to the details. <code>null</code> when the query does not answer.
	 */
	private SMEasy.ServerInfo system()
	{
		JsonNode values;
		try
		{
			HttpCall.Builder call = transport().call("GET", SYSTEM_CONFIGURATION).context("info", "systemconfiguration");
			for (String identifier : SYSTEM_IDENTIFIERS)
			{
				call.query("identifier", identifier);
			}
			values = transport().execute(call.build()).json();
		}
		catch (SMEasyException e)
		{
			log.debug("[{}] info: no system configuration ({})", name(), e.getMessage());
			return null;
		}
		if (!values.isArray() || values.size() == 0) return null;

		Map<String, String> details = new LinkedHashMap<>();
		for (JsonNode value : values)
		{
			String key = value.path("id").asText(value.path("name").asText(null));
			if (key != null && !value.path("value").isNull()) details.put(key, value.path("value").asText());
		}

		String version = details.get("VERSION");
		String build = null;
		if (version != null && version.trim().indexOf(' ') > 0)
		{
			build = version.trim().substring(version.trim().indexOf(' ') + 1).trim();
			version = version.trim().substring(0, version.trim().indexOf(' '));
		}

		log.debug("[{}] info: {} value(s) of the system configuration", name(), details.size());
		return new SMEasy.ServerInfo("AR System (BMC Helix)", version, build, details.get("DB_TYPE"), details.get("DB_VERSION"), details);
	}

	/**
	 * The version when the server settings have none (a Helix server): <code>pluginSvrConfigVersion</code> of
	 * <code>AR System Configuration Setting</code>, the version of the platform (verified 2026-12-12: 26.3.00); an error
	 * gives no version, not a failed <code>info</code>.
	 */
	private String version()
	{
		try
		{
			JsonNode entries = transport().execute(transport().call("GET", ENTRY + HelixEntries.segment("AR System Configuration Setting"))
					.query("q", "'Name' = \"pluginSvrConfigVersion\"")
					.query("fields", "values(Value)")
					.query("limit", 1)
					.context("info", "AR System Configuration Setting")
					.build()).json().path("entries");
			return entries.size() > 0 ? HelixEntries.raw(entries.get(0).path("values").get("Value")) : null;
		}
		catch (SMEasyException e)
		{
			log.debug("[{}] info: no version ({})", name(), e.getMessage());
			return null;
		}
	}

	/**
	 * Close the connector and log out the AR session.
	 */
	@Override
	public void close()
	{
		super.close();
		if (jwt != null) jwt.logout();
	}

	/**
	 * Get the keys of a form when they are asked for or configured: display field from the configured candidates
	 * (<code>keys.display</code>), linked keys <code>instance</code> (field 179) and <code>record</code> (field 379)
	 * unless configured (<code>keys.linked</code>); fields the form does not have are left out.
	 */
	private KeyConfig.Keys keys(HelixFormLoader.FormInfo form, boolean wanted)
	{
		if (!wanted && !keyConfig.configured()) return null;
		return keyConfig.resolve(form.type(), null, LINKED_KEYS);
	}

	private HelixFormLoader.FormInfo form(String name)
	{
		HelixFormLoader.FormInfo form = forms.get(checkName(name));
		if (form == null)
		{
			form = loader.load(name);
			forms.put(name, form);
			log.debug("[{}] describe {}: {} field(s)", name(), name, form.type().attributes().size());
		}

		return form;
	}

	private String qualification(ItemQuery query, HelixFormLoader.FormInfo form)
	{
		String nativeQuery = query.getNativeQuery();
		if (nativeQuery != null) return nativeQuery.trim().isEmpty() ? null : nativeQuery;

		return HelixQualification.criteria(query.getCriteria(), form);
	}

	private ItemPage<CoreItem> page(ItemQuery query, HelixFormLoader.FormInfo form, String qualification)
	{
		String name = query.getName();
		if (query.getLimit() > config().maxPageSize())
		{
			throw new IllegalArgumentException("Limit " + query.getLimit() + " exceeds the maximum page size " + config().maxPageSize());
		}

		KeyConfig.Keys keys = keys(form, query.isWithKeys());
		HttpCall call = fields(transport().call("GET", ENTRY + HelixEntries.segment(name)), form, query.getAttributes(), keys, query.isWithAttachments())
				.query("q", qualification)
				.query("sort", HelixQualification.sort(query.getSorts(), form))
				.query("offset", query.getOffset())
				.query("limit", query.getLimit())
				.context("search", name)
				.build();

		List<CoreItem> items = new ArrayList<>();
		for (JsonNode entry : transport().execute(call).json().path("entries"))
		{
			CoreItem item = CoreItem.of(name);
			HelixEntries.load(item, entry, form, query.isWithAttachments() ? downloads : null);
			if (keys != null) item.setKeys(keys.display(), keys.linked());
			items.add(item);
		}

		log.debug("[{}] search {} [{}] offset {}: {} item(s)", name(), name, qualification, query.getOffset(), items.size());
		return new ItemPage<>(items, query, null);
	}

	private long count(HelixFormLoader.FormInfo form, String qualification)
	{
		String name = form.type().name();
		int limit = config().maxPageSize();
		long count = 0;

		for (int offset = 0; ; offset += limit)
		{
			JsonNode entries = transport().execute(transport().call("GET", ENTRY + HelixEntries.segment(name))
					.query("q", qualification)
					.query("fields", "values(" + form.field(HelixFormLoader.REQUEST_ID) + ")")
					.query("sort", HelixQualification.sort(new ArrayList<ItemQuery.Sort>(), form))
					.query("offset", offset)
					.query("limit", limit)
					.context("count", name)
					.build()).json().path("entries");

			count += entries.size();
			if (entries.size() < limit)
			{
				log.debug("[{}] count {} [{}]: {}", name(), name, qualification, count);
				return count;
			}
		}
	}

	private HttpCall.Builder fields(HttpCall.Builder call, HelixFormLoader.FormInfo form, List<String> attributes, KeyConfig.Keys keys, boolean attachments)
	{
		if (attributes == null) return call;

		// the system fields the form has: a form without Submitter or Create Date (e.g. a configuration form) gives
		// 400 when they are asked for
		Set<String> fields = new LinkedHashSet<>();
		fields.add(form.field(HelixFormLoader.REQUEST_ID));
		for (int id : new int[] { HelixFormLoader.SUBMITTER, HelixFormLoader.CREATE_DATE, HelixFormLoader.LAST_MODIFIED_BY, HelixFormLoader.MODIFIED_DATE })
		{
			if (form.fieldNames().containsKey(id)) fields.add(form.field(id));
		}
		if (keys != null) fields.addAll(keys.attributes());
		for (String attribute : attributes) fields.add(HelixQualification.field(attribute, form));
		if (attachments) fields.addAll(form.attachmentFields());

		return call.query("fields", "values(" + String.join(",", fields) + ")");
	}

	private CoreItem reload(CoreItem item, HelixFormLoader.FormInfo form, String id, boolean attachments, String operation)
	{
		JsonNode entry = transport().execute(transport().call("GET", entryPath(item.getName(), id)).context(operation, item.getName()).build()).json();
		HelixEntries.load(item, entry, form, attachments ? downloads : null);
		KeyConfig.Keys keys = keys(form, false);
		if (keys != null) item.setKeys(keys.display(), keys.linked());

		return item;
	}

	private Map<String, AttachmentAttribute> assign(CoreItem item, HelixFormLoader.FormInfo form, Set<String> freed)
	{
		List<AttachmentAttribute> added = new ArrayList<>();
		for (AttachmentAttribute attachment : item.getAllAttachments())
		{
			if (attachment.isNew() && !attachment.isRemoved()) added.add(attachment);
		}

		Map<String, AttachmentAttribute> files = new LinkedHashMap<>();
		if (added.isEmpty()) return files;

		// an attachment named after an attachment field of the form (name or id) goes to that field, e.g. a copy
		for (Iterator<AttachmentAttribute> named = added.iterator(); named.hasNext(); )
		{
			AttachmentAttribute attachment = named.next();
			String field = attachment.getName();
			if (!form.attachmentFields().contains(field))
			{
				for (AttributeDefinition definition : form.type().attributes())
				{
					if (field.equals(definition.id())) field = definition.name();
				}
			}
			if (field != null && form.attachmentFields().contains(field) && !files.containsKey(field))
			{
				files.put(field, attachment);
				named.remove();
			}
		}
		if (added.isEmpty()) return files;

		Set<String> occupied = new LinkedHashSet<>(files.keySet());
		if (item.getId() != null && !form.attachmentFields().isEmpty())
		{
			JsonNode values = transport().execute(transport().call("GET", entryPath(item.getName(), item.getId()))
					.query("fields", "values(" + String.join(",", form.attachmentFields()) + ")")
					.context("update", item.getName())
					.build()).json().path("values");

			for (String field : form.attachmentFields())
			{
				if (values.hasNonNull(field) && !freed.contains(field)) occupied.add(field);
			}
		}

		Iterator<AttachmentAttribute> next = added.iterator();
		for (String field : form.attachmentFields())
		{
			if (!next.hasNext()) break;
			if (!occupied.contains(field)) files.put(field, next.next());
		}

		if (next.hasNext())
		{
			throw new ValidationException("No free attachment field on form '" + item.getName() + "' (" + form.attachmentFields().size() + " fields)",
					details(item.getId() != null ? "update" : "create", item.getName()).build(),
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

		if (!errors.isEmpty()) throw new ValidationException("Mandatory attributes missing", details("create", item.getName()).build(), errors);
	}

	private static String entryPath(String form, String id)
	{
		if (id == null || id.isEmpty() || id.contains("/")) throw new ValidationException("Invalid entry id '" + id + "'", List.of());
		return ENTRY + HelixEntries.segment(form) + "/" + HelixEntries.segment(id);
	}

	private static String checkName(String name)
	{
		if (name == null || name.trim().isEmpty() || name.contains("/")) throw new ValidationException("Invalid form name '" + name + "'", List.of());
		return name;
	}
}
