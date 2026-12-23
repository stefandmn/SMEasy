package org.smeasy.snow;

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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.smeasy.core.api.SMEasy;
import org.smeasy.core.api.config.AuthConfig;
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.config.KeyConfig;
import org.smeasy.core.api.exception.ConflictException;
import org.smeasy.core.api.exception.FieldError;
import org.smeasy.core.api.exception.ItemNotFoundException;
import org.smeasy.core.api.exception.NotSupportedException;
import org.smeasy.core.api.exception.PartialFailureException;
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
import org.smeasy.core.api.schema.ItemType;
import org.smeasy.core.http.HttpBody;
import org.smeasy.core.http.HttpCall;
import org.smeasy.core.http.HttpConnector;
import org.smeasy.core.http.HttpResult;
import org.smeasy.core.http.Json;
import org.smeasy.core.http.auth.AuthProviders;
import org.smeasy.core.spi.PackageSupport;
import org.smeasy.core.spi.TokenStore;
import org.smeasy.snow.impl.ServiceNowAttachments;
import org.smeasy.snow.impl.ServiceNowConditionalUpdate;
import org.smeasy.snow.impl.ServiceNowErrorMapper;
import org.smeasy.snow.impl.ServiceNowItemTypeLoader;
import org.smeasy.snow.impl.ServiceNowPackages;
import org.smeasy.snow.impl.ServiceNowQueryTranslator;
import org.smeasy.snow.impl.ServiceNowRecords;
import org.smeasy.snow.impl.ServiceNowServerInfo;
import org.smeasy.snow.impl.ServiceNowSettings;
import org.smeasy.snow.impl.ServiceNowValues;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Connector to a ServiceNow instance, over the REST APIs: Table API (<code>/api/now/table</code>), Aggregate API
 * (<code>/api/now/stats</code>), Attachment API and custom Scripted REST APIs ({@link #invoke}).
 * Thread-safe; create it once and close it when no longer needed.
 * <pre>
 * ServiceNowConnector snow = ServiceNowConnector.create(ConnectorConfig.builder()
 *         .name("pdi").type("snow").url("https://&lt;instance&gt;.service-now.com")
 *         .auth(AuthConfig.oauthClientCredentials(null, clientId, clientSecret, null))
 *         .build());
 * </pre>
 * Adapter settings are read from {@link ConnectorConfig#extra()}, see {@link ServiceNowSettings}.
 * <p>
 * Notes:
 * <ul>
 * 	<li>reads ask for display values only when selected ({@link ItemQuery#withDisplayValues()}), with
 * 	<code>sysparm_display_value=all</code>, so raw values stay available;</li>
 * 	<li>criteria and sort attributes are checked against the cached table description, when loaded, because
 * 	ServiceNow silently ignores unknown fields (and then returns the whole table);</li>
 * 	<li>attachments are uploaded after the record is written, one call each; a failed upload or delete gives a
 * 	{@link PartialFailureException} carrying the written item;</li>
 * 	<li>{@link #merge} is not atomic (search on the keys, then create or update);</li>
 * 	<li>{@link #updateIf} is not atomic, see {@link ServiceNowConditionalUpdate}.</li>
 * </ul>
 */
public final class ServiceNowConnector extends HttpConnector implements PackageSupport
{
	private static final Logger log = LoggerFactory.getLogger(ServiceNowConnector.class);

	/** Connector type. */
	public static final String TYPE = "snow";

	/** Default path of the OAuth token endpoint. */
	public static final String TOKEN_PATH = "/oauth_token.do";

	private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]+");
	private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]+");

	private final ServiceNowSettings settings;
	private final KeyConfig keyConfig;
	private final ServiceNowItemTypeLoader loader;
	private final ServiceNowQueryTranslator translator = new ServiceNowQueryTranslator();
	private final Map<String, ServiceNowItemTypeLoader.TableInfo> cache = new ConcurrentHashMap<>();
	private final ServiceNowAttachments attachments;
	private final ServiceNowConditionalUpdate conditional;
	private final ServiceNowPackages packages = new ServiceNowPackages(this);

	private ServiceNowConnector(ConnectorConfig config, TokenStore tokenStore)
	{
		super(TYPE, config, new ServiceNowErrorMapper(config.name(), config.auth() != null && config.auth().type() == AuthConfig.Type.BASIC),
				anonymous -> AuthProviders.create(config, anonymous, TOKEN_PATH, tokenStore));

		this.settings = ServiceNowSettings.from(config);
		this.keyConfig = KeyConfig.from(config);
		this.loader = new ServiceNowItemTypeLoader(transport(), settings);
		this.attachments = new ServiceNowAttachments(transport());
		this.conditional = new ServiceNowConditionalUpdate(this);
	}

	/**
	 * Create a connector; OAuth tokens are kept in memory.
	 *
	 * @param config connector configuration, of type {@value #TYPE}
	 * @return new connector
	 */
	public static ServiceNowConnector create(ConnectorConfig config)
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
	public static ServiceNowConnector create(ConnectorConfig config, TokenStore tokenStore)
	{
		return new ServiceNowConnector(config, tokenStore);
	}

	/**
	 * Get the server information: system properties, and with basic authentication the main values of
	 * <code>xmlstats.do</code> (build, node, JVM, database), read through a short UI session.
	 *
	 * @return server information
	 */
	@Override
	public SMEasy.ServerInfo info()
	{
		checkOpen();

		SMEasy.ServerInfo info = ServiceNowServerInfo.read(transport(), config());
		log.debug("[{}] info: {} {} ({})", name(), info.product(), info.version(), info.build());
		return info;
	}

	@Override
	public CoreItem newItem(String name)
	{
		checkOpen();

		ServiceNowItemTypeLoader.TableInfo info = describeInfo(name);

		if (!info.webServiceAccess() || (settings.strictTables() && info.configuration()))
		{
			throw new NotSupportedException(!info.webServiceAccess() ? "Table is not accessible through web services (ws_access=false)"
					: "Configuration tables (extending sys_metadata) are not supported", details("newItem", name).build());
		}

		CoreItem item = CoreItem.of(name);

		for (AttributeDefinition definition : info.type().attributes())
		{
			if (!ServiceNowRecords.SYSTEM_FIELDS.contains(definition.name()))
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

		return describeInfo(name).type();
	}

	@Override
	public CoreItem read(ItemQuery select, String id)
	{
		checkOpen();

		String name = checkName(select.getName());
		KeyConfig.Keys keys = keys(name, select.isWithKeys());
		HttpCall call = read(transport().call("GET", "/api/now/table/" + name + "/" + checkId(id)), name,
				select.getAttributes(), select.isWithDisplayValues(), keys).context("read", name).build();

		try
		{
			JsonNode record = transport().execute(call).json().path("result");
			CoreItem item = ServiceNowRecords.toItem(name, record, cachedType(name));

            if (keys != null) item.setKeys(keys.display(), keys.linked());
			if (select.isWithAttachments()) loadAttachments(name, Collections.singletonList(item));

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
		return page(query, encoded(query));
	}

	@Override
	public Stream<CoreItem> stream(ItemQuery query)
	{
		checkOpen();

		String encoded = encoded(query);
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

					ItemPage<CoreItem> page = page(next, encoded);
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

		String criteria = query.getNativeQuery();

		if (criteria == null)
		{
			checkAttributes(query, "count");
			criteria = translator.criteria(query.getCriteria());
		}

		HttpResult result = transport().execute(transport().call("GET", "/api/now/stats/" + checkName(query.getName()))
				.query("sysparm_count", true)
				.query("sysparm_query", criteria.isEmpty() ? null : criteria)
				.context("count", query.getName())
				.build());

		String count = Json.text(result.json().path("result").path("stats"), "count");
		long value = count != null ? Long.parseLong(count) : 0;
		log.debug("[{}] count {} [{}]: {}", name(), query.getName(), criteria, value);

		return value;
	}

	@Override
	public CoreItem create(CoreItem item)
	{
		checkOpen();
		String name = checkName(item.getName());
		checkMandatory(item);
		List<AttachmentAttribute> added = pending(item, true);

		List<Attribute> values = new ArrayList<>();
		for (Attribute attribute : item.getAttributes())
		{
			if (attribute.getValue() != null || attribute.isModified()) values.add(attribute);
		}

		HttpResult result = transport().execute(write(transport().call("POST", "/api/now/table/" + name), values).context("create", name).build());

		ServiceNowRecords.load(item, result.json().path("result"), cachedType(name));
		loadKeys(item, name);
		log.debug("[{}] create {}: {} ({} attribute(s))", name(), name, item.getId(), values.size());

		return writeAttachments(item, "create", added, new ArrayList<AttachmentAttribute>());
	}

	@Override
	public CoreItem update(CoreItem item)
	{
		checkOpen();

		String name = checkName(item.getName());

		if (item.getId() == null) throw new IllegalStateException("Cannot update item '" + name + "' without id");

        List<AttachmentAttribute> added = pending(item, true);
		List<AttachmentAttribute> removed = pending(item, false);

		if (!item.getModifiedAttributes().isEmpty())
		{
			log.debug("[{}] update {} {}: {} attribute(s)", name(), name, item.getId(), item.getModifiedAttributes().size());
			HttpResult result = transport().execute(write(transport().call("PATCH", "/api/now/table/" + name + "/" + checkId(item.getId())), item.getModifiedAttributes()).context("update", name).build());

			ServiceNowRecords.load(item, result.json().path("result"), cachedType(name));
			loadKeys(item, name);
		}

		return writeAttachments(item, "update", added, removed);
	}

	@Override
	public CoreItem merge(CoreItem item, String... keyAttributes)
	{
		checkOpen();

		if (keyAttributes.length == 0) throw new IllegalArgumentException("Merge requires at least one key attribute");

		List<Criteria> keys = new ArrayList<>();
		for (String key : keyAttributes) keys.add(Criteria.eq(key, item.get(key)));

		ItemQuery query = ItemQuery.of(item.getName()).where(Criteria.and(keys.toArray(Criteria[]::new))).limit(2);
		List<CoreItem> found = search(query.select()).items();

		log.debug("[{}] merge {} on {}: {} match(es)", name(), item.getName(), List.of(keyAttributes), found.size());
		if (found.isEmpty()) return create(item);
		if (found.size() > 1) throw new ConflictException("More than one record matches the merge keys " + List.of(keyAttributes), details("merge", item.getName()).build());

		CoreItem existing = found.get(0);
		item.setSystemFields(existing.getId(), existing.getCreatedOn(), existing.getCreatedBy(), existing.getModifiedOn(),
				existing.getModifiedBy(), existing.getVersion(), existing.getActualType());

		return update(item);
	}

	@Override
	public CoreItem updateIf(CoreItem item, Criteria condition)
	{
		checkOpen();

		if (item.getId() == null) throw new IllegalStateException("Cannot update item '" + item.getName() + "' without id");

        return conditional.updateIf(item, condition);
	}

	@Override
	public void delete(String name, String id)
	{
		checkOpen();

		transport().execute(transport().call("DELETE", "/api/now/table/" + checkName(name) + "/" + checkId(id)).context("delete", name).build());
		log.debug("[{}] delete {} {}", name(), name, id);
	}

	private ServiceNowItemTypeLoader.TableInfo describeInfo(String name)
	{
		ServiceNowItemTypeLoader.TableInfo info = cache.get(checkName(name));

		if (info == null)
		{
			info = loader.loadInfo(name);
			cache.put(name, info);
			log.debug("[{}] describe {}: {} attribute(s)", name(), name, info.type().attributes().size());
		}

		return info;
	}

	private String encoded(ItemQuery query)
	{
		String nativeQuery = query.getNativeQuery();

		if (nativeQuery == null)
		{
			checkAttributes(query, "search");
			return translator.translate(query.getCriteria(), query.getSorts());
		}

		if (query.getSorts().isEmpty()) return translator.withTieBreaker(nativeQuery);

		String sorts = translator.translate(null, query.getSorts());

		return nativeQuery.trim().isEmpty() ? sorts : nativeQuery + "^" + sorts;
	}

	private ItemPage<CoreItem> page(ItemQuery query, String encodedQuery)
	{
		String name = checkName(query.getName());

		if (query.getLimit() > config().maxPageSize())
		{
			throw new IllegalArgumentException("Limit " + query.getLimit() + " exceeds the maximum page size " + config().maxPageSize());
		}

		KeyConfig.Keys keys = keys(name, query.isWithKeys());
		HttpCall call = read(transport().call("GET", "/api/now/table/" + name), name, query.getAttributes(), query.isWithDisplayValues(), keys)
				.query("sysparm_query", encodedQuery)
				.query("sysparm_limit", query.getLimit())
				.query("sysparm_offset", query.getOffset())
				.query("sysparm_no_count", !query.isWithTotal())
				.context("search", name)
				.build();

		HttpResult result = transport().execute(call);
		ItemType type = cachedType(name);

		List<CoreItem> items = new ArrayList<>();
		for (JsonNode record : result.json().path("result"))
		{
			CoreItem item = ServiceNowRecords.toItem(name, record, type);
			if (keys != null) item.setKeys(keys.display(), keys.linked());
			items.add(item);
		}

		if (query.isWithAttachments()) loadAttachments(name, items);

		Long total = query.isWithTotal() ? result.header("X-Total-Count").map(Long::parseLong).orElse(null) : null;
		log.debug("[{}] search {} [{}] offset {}: {} item(s){}", name(), name, encodedQuery, query.getOffset(), items.size(), total != null ? " of " + total : "");

        return new ItemPage<>(items, query, total);
	}

	/**
	 * Get the keys of a table when they are asked for or configured: display field from the dictionary (or the
	 * configured candidates), linked keys only when configured (<code>keys.linked</code>).
	 */
	private KeyConfig.Keys keys(String name, boolean wanted)
	{
		if (!wanted && !keyConfig.configured()) return null;

		ServiceNowItemTypeLoader.TableInfo info = describeInfo(name);

        return keyConfig.resolve(info.type(), info.displayField(), null);
	}

	private void loadKeys(CoreItem item, String name)
	{
		KeyConfig.Keys keys = keys(name, false);

        if (keys != null) item.setKeys(keys.display(), keys.linked());
	}

	private HttpCall.Builder read(HttpCall.Builder call, String name, List<String> attributes, boolean displayValues, KeyConfig.Keys keys)
	{
		if (attributes != null)
		{
			Set<String> fields = new LinkedHashSet<>(ServiceNowRecords.SYSTEM_FIELDS);
			fields.add("sys_class_name");
			if (keys != null) fields.addAll(keys.attributes());
			for (String attribute : attributes) fields.add(ServiceNowQueryTranslator.field(attribute));
			call.query("sysparm_fields", String.join(",", fields));
		}

		return call.query("sysparm_display_value", displayValues ? "all" : "false").query("sysparm_exclude_reference_link", true);
	}

	private HttpCall.Builder write(HttpCall.Builder call, List<Attribute> values)
	{
		ObjectNode body = Json.mapper().createObjectNode();
		for (Attribute attribute : values)
		{
			body.put(ServiceNowQueryTranslator.field(attribute.getName()), ServiceNowValues.encode(attribute));
		}

		return call.body(HttpBody.ofJsonValue(body)).query("sysparm_display_value", "false").query("sysparm_exclude_reference_link", true);
	}

	private void checkMandatory(CoreItem item)
	{
		List<FieldError> errors = new ArrayList<>();

		for (Attribute attribute : item.getAttributes())
		{
			Object value = attribute.getValue();
			if (attribute.isMandatory() && (value == null || "".equals(value)))
			{
				errors.add(new FieldError(attribute.getName(), FieldError.Reason.MANDATORY, "Mandatory attribute '" + attribute.getName() + "' has no value"));
			}
		}

		if (!errors.isEmpty()) throw new ValidationException("Mandatory attributes missing", details("create", item.getName()).build(), errors);
	}

	private void loadAttachments(String name, List<CoreItem> items)
	{
		List<String> ids = new ArrayList<>();
		for (CoreItem item : items) ids.add(item.getId());
		Map<String, List<AttachmentAttribute>> found = attachments.list(name, ids);

		for (CoreItem item : items)
		{
			List<AttachmentAttribute> stored = found.get(item.getId());
			if (stored == null) continue;

			for (AttachmentAttribute attachment : stored) item.setAttachment(attachment);
		}
	}

	private static List<AttachmentAttribute> pending(CoreItem item, boolean added)
	{
		List<AttachmentAttribute> pending = new ArrayList<>();
		for (AttachmentAttribute attachment : item.getAllAttachments())
		{
			if (added ? attachment.isNew() : attachment.isRemoved() && !attachment.isNew()) pending.add(attachment);
		}

		return pending;
	}

	private CoreItem writeAttachments(CoreItem item, String operation, List<AttachmentAttribute> added, List<AttachmentAttribute> removed)
	{
		List<SMEasyException> failures = new ArrayList<>();

		for (AttachmentAttribute attachment : added)
		{
			try
			{
				AttachmentAttribute stored = attachments.upload(item.getName(), item.getId(), attachment);
				item.dropAttachment(attachment.getName());
				item.setAttachment(stored);
			}
			catch (SMEasyException e)
			{
				// keep the new attachment, so a later update uploads it again
				item.setAttachment(attachment);
				failures.add(e);
			}
		}

		for (AttachmentAttribute attachment : removed)
		{
			try
			{
				attachments.delete(item.getName(), attachment);
				item.dropAttachment(attachment.getName());
			}
			catch (SMEasyException e)
			{
				// keep the removed attachment, so a later update deletes it again
				item.setAttachment(attachment);
				failures.add(e);
			}
		}

		if (!failures.isEmpty())
		{
			throw new PartialFailureException("Record written, but " + failures.size() + " attachment operation(s) failed",
					details(operation, item.getName()).build(), item, failures);
		}

		return item;
	}

	private void checkAttributes(ItemQuery query, String operation)
	{
		String name = query.getName();
		List<String> attributes = new ArrayList<>();

		if (query.getCriteria() != null) collect(query.getCriteria(), attributes);
		for (ItemQuery.Sort sort : query.getSorts()) attributes.add(sort.attribute());
		if (attributes.isEmpty()) return;

		// fields to check: the first part of a dot-walk, system fields left out (always there)
		Map<String, String> fields = new LinkedHashMap<>();
		for (String attribute : attributes)
		{
			String field = ServiceNowQueryTranslator.field(attribute);
			String root = field.contains(".") ? field.substring(0, field.indexOf('.')) : field;
			if (SysAttr.fromAttribute(attribute) == null && !ServiceNowRecords.SYSTEM_FIELDS.contains(root)) fields.putIfAbsent(root, attribute);
		}
		if (fields.isEmpty()) return;

		// ServiceNow ignores a condition on an unknown field (no error, wrong results)
		ItemType type = cachedType(name);
		if (type != null)
		{
			for (Map.Entry<String, String> field : fields.entrySet())
			{
				if (type.attribute(field.getKey()) == null) throw unknownAttribute(field.getValue(), name, operation);
			}
			return;
		}
		if (!settings.checkAttributes()) return;

		// without the table description: one small call, the fields asked for come back, an unknown one does not
		HttpResult probe = transport().execute(transport().call("GET", "/api/now/table/" + checkName(name))
				.query("sysparm_fields", String.join(",", fields.keySet()))
				.query("sysparm_limit", 1)
				.query("sysparm_exclude_reference_link", true)
				.context("check", name)
				.build());
		JsonNode records = probe.json().path("result");
		if (records.size() == 0)
		{
			log.debug("[{}] {} {}: no record, the fields {} are not checked", name(), operation, name, fields.keySet());
			return;
		}

		JsonNode record = records.get(0);
		for (Map.Entry<String, String> field : fields.entrySet())
		{
			if (!record.has(field.getKey())) throw unknownAttribute(field.getValue(), name, operation);
		}
		log.debug("[{}] {} {}: fields {} checked", name(), operation, name, fields.keySet());
	}

	private ValidationException unknownAttribute(String attribute, String name, String operation)
	{
		return new ValidationException("Unknown attribute '" + attribute + "' for table '" + name + "'", details(operation, name).build(),
				List.of(new FieldError(attribute, FieldError.Reason.POLICY, "Unknown attribute")));
	}

	private static void collect(Criteria criteria, List<String> attributes)
	{
		if (!criteria.isGroup()) attributes.add(criteria.getAttribute());
		for (Criteria child : criteria.getChildren()) collect(child, attributes);
	}

	private ItemType cachedType(String name)
	{
		ServiceNowItemTypeLoader.TableInfo info = cache.get(name);
		return info != null ? info.type() : null;
	}

	private static String checkName(String name)
	{
		if (name == null || !NAME.matcher(name).matches()) throw new ValidationException("Invalid table name '" + name + "'", List.of());
		return name;
	}

	private static String checkId(String id)
	{
		if (id == null || !ID.matcher(id).matches()) throw new ValidationException("Invalid record id '" + id + "'", List.of());
		return id;
	}

	/**
	 * Get the update sets of the instance (packages).
	 *
	 * @param filter text the names contain, <code>null</code> for all
	 * @return update sets, sorted by name
	 */
	@Override
	public List<PackageSupport.Package> packages(String filter)
	{
		return packages.packages(filter);
	}

	/**
	 * Export an update set to the XML file of the platform ("Export to XML"): a remote update set and its
	 * <code>sys_update_xml</code> records, read with the Table API.
	 *
	 * @param name sys_id or name of the update set (a name must be unique)
	 * @param out  stream receiving the XML
	 * @return number of <code>sys_update_xml</code> records exported
	 */
	@Override
	public int exportPackage(String name, OutputStream out)
	{
		int count = packages.export(name, out);
		log.info("[{}] update set '{}' exported: {} record(s)", name(), name, count);
		return count;
	}

	/**
	 * Export a scoped application as one update set, as "Publish to Update Set" of Studio gives it: the current
	 * version of each object of the application, read with the Table API; nothing is written on the instance.
	 *
	 * @param application sys_id or scope of the application
	 * @param previous    updates of the previous release, name and payload: those deleted since are exported as
	 *                    deletions; <code>null</code> or empty for no deletions
	 * @param out         stream receiving the XML
	 * @return number of <code>sys_update_xml</code> records exported
	 */
	@Override
	public int exportApplication(String application, Map<String, String> previous, OutputStream out)
	{
		int count = packages.exportApplication(application, previous, out);
		log.info("[{}] application '{}' exported: {} record(s)", name(), application, count);
		return count;
	}
}
