package org.smeasy.snow.capture;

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
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.smeasy.core.api.config.AuthConfig;
import org.smeasy.core.api.config.ConfigMapper;
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.config.RetryPolicy;
import org.smeasy.core.http.HttpBody;
import org.smeasy.core.http.HttpCall;
import org.smeasy.core.http.HttpClients;
import org.smeasy.core.http.HttpResult;
import org.smeasy.core.http.HttpTransport;
import org.smeasy.core.http.Json;
import org.smeasy.core.http.auth.AuthProviders;
import org.smeasy.core.http.auth.BasicAuthProvider;
import org.smeasy.snow.ServiceNowConnector;
import org.smeasy.snow.internal.ServiceNowErrorMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * Captures real ServiceNow responses for the behaviour still to verify on an instance.
 * Not a unit test: run explicitly with <code>ant capture</code>.
 * <p>
 * Usage: <code>PdiCapture &lt;config.properties&gt; &lt;output dir&gt; [--write]</code>. Without <code>--write</code>
 * only reads are executed; with it, one test incident (with one attachment) is created, changed and deleted.
 * Raw responses are written to the output directory (keep it outside the project: they contain instance data).
 * Credentials are never written.
 */
public final class PdiCapture
{
	private static final String MARKER = "SMEasy capture - safe to delete";
	private static final Set<String> HEADERS = Set.of("content-type", "x-total-count", "link", "retry-after", "www-authenticate");

	private final HttpTransport transport;
	private final Path output;
	private int count;

	private PdiCapture(HttpTransport transport, Path output)
	{
		this.transport = transport;
		this.output = output;
	}

	/**
	 * Run the capture.
	 *
	 * @param args configuration file, output directory, optional <code>--write</code>
	 * @throws Exception on I/O errors
	 */
	public static void main(String[] args) throws Exception
	{
		if (args.length < 2)
		{
			System.err.println("usage: PdiCapture <config.properties> <output dir> [--write]");
			System.exit(2);
		}

		ConnectorConfig loaded = ConfigMapper.fromProperties(Path.of(args[0]));
		ConnectorConfig config = new ConnectorConfig(loaded.name(), loaded.type(), loaded.url(), loaded.auth(), loaded.timeout(),
				loaded.pageSize(), loaded.maxPageSize(), RetryPolicy.disabled(), loaded.tls(), loaded.proxy(), loaded.extra());
		boolean write = List.of(args).contains("--write");

		ServiceNowErrorMapper mapper = new ServiceNowErrorMapper(config.name(), config.auth() != null && config.auth().type() == AuthConfig.Type.BASIC);
		HttpTransport anonymous = new HttpTransport(HttpClients.create(config), config, null, mapper);
		HttpTransport transport = anonymous.withAuth(AuthProviders.create(config, anonymous, ServiceNowConnector.TOKEN_PATH, null));

		Path output = Path.of(args[1]);
		Files.createDirectories(output);

		PdiCapture capture = new PdiCapture(transport, output);
		capture.reads();
		capture.errors(anonymous, config);
		if (write) capture.writes();

		System.out.println("Captured " + capture.count + " responses in " + output.toAbsolutePath());
	}

	private void reads()
	{
		table("hierarchy-incident", "sys_db_object", "name=incident", "name,label,super_class.name,ws_access,sys_id", 1);
		table("hierarchy-task", "sys_db_object", "name=task", "name,label,super_class.name,ws_access,sys_id", 1);
		table("dictionary", "sys_dictionary", "nameINincident,task^elementISNOTEMPTY",
				"name,element,column_label,internal_type,internal_type.scalar_type,max_length,mandatory,read_only,reference,choice,sys_id", 1000);
		table("dictionary-override", "sys_dictionary_override", "nameINincident,task", "", 100);
		table("choices", "sys_choice", "nameINincident,task^inactive=false^language=en^ORDERBYelement^ORDERBYsequence",
				"name,element,value,label,sequence,dependent_value", 1000);

		String fields = "sys_id,number,sys_class_name,sys_created_on,sys_created_by,sys_updated_on,sys_updated_by,sys_mod_count,"
				+ "opened_at,business_duration,calendar_stc,comments,work_notes,assignment_group,caller_id,state,active,priority";
		for (String mode : List.of("false", "true", "all"))
		{
			save("incident-display-" + mode, transport.call("GET", "/api/now/table/incident")
					.query("sysparm_query", "ORDERBYDESCsys_created_on").query("sysparm_fields", fields)
					.query("sysparm_display_value", mode).query("sysparm_limit", 1));
		}
		save("incident-reference-link", transport.call("GET", "/api/now/table/incident")
				.query("sysparm_fields", "sys_id,caller_id,assignment_group").query("sysparm_limit", 1));
		save("incident-total-count", transport.call("GET", "/api/now/table/incident")
				.query("sysparm_fields", "sys_id").query("sysparm_limit", 1).query("sysparm_no_count", false));
		save("currency-alm_asset", transport.call("GET", "/api/now/table/alm_asset")
				.query("sysparm_fields", "sys_id,cost").query("sysparm_display_value", "all").query("sysparm_limit", 1));
		save("stats-incident", transport.call("GET", "/api/now/stats/incident").query("sysparm_count", true));
		save("sort-by-state", transport.call("GET", "/api/now/table/incident")
				.query("sysparm_query", "ORDERBYstate").query("sysparm_fields", "sys_id,state").query("sysparm_display_value", "all").query("sysparm_limit", 20));
	}

	private void errors(HttpTransport anonymous, ConnectorConfig config)
	{
		save("error-invalid-table", transport.call("GET", "/api/now/table/smeasy_no_such_table").query("sysparm_limit", 1));
		save("error-record-not-found", transport.call("GET", "/api/now/table/incident/00000000000000000000000000000000"));
		save("error-invalid-query-field", transport.call("GET", "/api/now/table/incident")
				.query("sysparm_query", "smeasy_no_such_field=1").query("sysparm_fields", "sys_id").query("sysparm_limit", 2).query("sysparm_no_count", false));

		String username = config.auth() != null && config.auth().type() == AuthConfig.Type.BASIC ? config.auth().username() : "smeasy-capture";
		HttpTransport wrong = anonymous.withAuth(new BasicAuthProvider(AuthConfig.basic(username, "wrong-password-" + System.nanoTime())));
		saveWith(wrong, "error-401-basic", wrong.call("GET", "/api/now/table/incident").query("sysparm_limit", 1));

		saveWith(anonymous, "error-oauth-invalid-client", anonymous.call("POST", ServiceNowConnector.TOKEN_PATH)
				.body(HttpBody.ofForm(java.util.Map.of("grant_type", "client_credentials", "client_id", "smeasy-invalid", "client_secret", "x"))));
	}

	private void writes()
	{
		ObjectNode body = Json.mapper().createObjectNode().put("short_description", MARKER).put("description", "Created by the SMEasy PDI capture tool");
		JsonNode created = save("write-create", transport.call("POST", "/api/now/table/incident")
				.query("sysparm_exclude_reference_link", true).body(HttpBody.ofJsonValue(body)));

		String id = created.path("body").path("result").path("sys_id").asText(null);
		if (id == null) return;

		try
		{
			save("write-patch", transport.call("PATCH", "/api/now/table/incident/" + id)
					.body(HttpBody.ofJson("{\"impact\":\"2\"}")));
			save("write-put", transport.call("PUT", "/api/now/table/incident/" + id)
					.body(HttpBody.ofJson("{\"urgency\":\"2\"}")));
			save("write-after-put", transport.call("GET", "/api/now/table/incident/" + id)
					.query("sysparm_fields", "sys_id,short_description,description,impact,urgency,sys_mod_count"));
			save("write-journal", transport.call("PATCH", "/api/now/table/incident/" + id)
					.body(HttpBody.ofJson("{\"work_notes\":\"SMEasy capture note\"}")));
			save("write-journal-read", transport.call("GET", "/api/now/table/incident/" + id)
					.query("sysparm_fields", "sys_id,work_notes,comments").query("sysparm_display_value", "all"));

			JsonNode upload = save("attachment-upload", transport.call("POST", "/api/now/attachment/file")
					.query("table_name", "incident").query("table_sys_id", id).query("file_name", "smeasy-capture.txt")
					.body(HttpBody.ofBytes("SMEasy capture".getBytes(StandardCharsets.UTF_8), "text/plain")));
			save("attachment-list", transport.call("GET", "/api/now/attachment")
					.query("sysparm_query", "table_name=incident^table_sys_id=" + id));

			String attachment = upload.path("body").path("result").path("sys_id").asText(null);
			if (attachment != null)
			{
				save("attachment-download", transport.call("GET", "/api/now/attachment/" + attachment + "/file").header("Accept", "*/*"));
				save("attachment-delete", transport.call("DELETE", "/api/now/attachment/" + attachment));
			}
		}
		finally
		{
			save("write-delete", transport.call("DELETE", "/api/now/table/incident/" + id));
			save("write-delete-again", transport.call("DELETE", "/api/now/table/incident/" + id));
		}
	}

	private void table(String file, String table, String query, String fields, int limit)
	{
		HttpCall.Builder call = transport.call("GET", "/api/now/table/" + table).query("sysparm_query", query)
				.query("sysparm_exclude_reference_link", true).query("sysparm_limit", limit);
		if (!fields.isEmpty()) call.query("sysparm_fields", fields);

		save(file, call);
	}

	private JsonNode save(String file, HttpCall.Builder call)
	{
		return saveWith(transport, file, call);
	}

	private JsonNode saveWith(HttpTransport via, String file, HttpCall.Builder builder)
	{
		HttpCall call = builder.throwOnError(false).context("capture", null).build();
		ObjectNode entry = Json.mapper().createObjectNode();
		entry.put("request", call.method() + " " + call.uri().getRawPath() + (call.uri().getRawQuery() != null ? "?" + call.uri().getRawQuery() : ""));

		try
		{
			HttpResult result = via.execute(call);
			entry.put("status", result.status());

			ObjectNode headers = entry.putObject("headers");
			result.headers().forEach((name, values) -> {
				if (HEADERS.contains(name.toLowerCase())) headers.put(name.toLowerCase(), String.join(", ", values));
			});

			String type = result.contentType();
			if (type != null && type.contains("json") && result.body().length > 0) entry.set("body", result.json());
			else entry.put("text", result.bodyAsString());
		}
		catch (RuntimeException e)
		{
			entry.put("exception", e.getClass().getSimpleName() + ": " + e.getMessage());
		}

		try
		{
			Files.write(output.resolve(String.format("%02d-%s.json", ++count, file)),
					Json.mapper().writerWithDefaultPrettyPrinter().writeValueAsBytes(entry));
		}
		catch (java.io.IOException e)
		{
			throw new java.io.UncheckedIOException(e);
		}

		System.out.println(String.format("%-28s %s", file, entry.path("status").asText(entry.path("exception").asText())));
		return entry;
	}
}
