package org.smeasy.snow.internal;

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

import org.smeasy.core.api.exception.AuthenticationException;
import org.smeasy.core.api.exception.ErrorDetails;
import org.smeasy.core.api.exception.FieldError;
import org.smeasy.core.api.exception.ItemNotFoundException;
import org.smeasy.core.api.exception.ItemTypeNotFoundException;
import org.smeasy.core.api.exception.SMEasyException;
import org.smeasy.core.api.exception.ValidationException;
import org.smeasy.core.http.HttpCall;
import org.smeasy.core.http.HttpResult;
import org.smeasy.core.http.errors.DefaultHttpErrorMapper;
import org.smeasy.snow.ServiceNowConnector;

import java.util.List;
import java.util.Set;

/**
 * ServiceNow specific error mapping, on top of {@link DefaultHttpErrorMapper}. ServiceNow error bodies have the
 * shape <code>{"error":{"message":..,"detail":..},"status":"failure"}</code>.
 * <ul>
 * 	<li>401 with Basic authentication: hint about the role <code>snc_basic_auth_api_access</code>;</li>
 * 	<li>404 on a record operation: {@link ItemNotFoundException};</li>
 * 	<li>400 "Invalid table ...": {@link ItemTypeNotFoundException} (to verify);</li>
 * 	<li>403 "Operation Failed" (business rule abort, data policy): {@link ValidationException} (to verify).</li>
 * </ul>
 */
public final class ServiceNowErrorMapper extends DefaultHttpErrorMapper
{
	private static final Set<String> RECORD_OPERATIONS = Set.of("read", "update", "delete", "updateIf");

	private final boolean basicAuth;

	/**
	 * Create a mapper.
	 *
	 * @param connector connector name
	 * @param basicAuth <code>true</code> when the connector uses Basic authentication
	 */
	public ServiceNowErrorMapper(String connector, boolean basicAuth)
	{
		super(ServiceNowConnector.TYPE, connector);
		this.basicAuth = basicAuth;
	}

	@Override
	public SMEasyException map(HttpCall call, HttpResult result)
	{
		ErrorDetails details = details(call, result);
		String message = details.nativeMessage() != null ? details.nativeMessage() : "";

		if (result.status() == 401 && basicAuth && !"token".equals(call.operation()))
		{
			return new AuthenticationException("Authentication failed (with Basic authentication, recent instances "
					+ "require the role snc_basic_auth_api_access or a Basic Auth exception for the user)", details);
		}
		if (result.status() == 404 && RECORD_OPERATIONS.contains(call.operation()))
		{
			return new ItemNotFoundException("Record not found", details);
		}
		if (result.status() == 400 && message.startsWith("Invalid table"))
		{
			return new ItemTypeNotFoundException("Table not found", details);
		}
		if (result.status() == 403 && message.startsWith("Operation Failed"))
		{
			return new ValidationException("Operation rejected by a business rule or data policy", details,
					List.of(new FieldError(null, FieldError.Reason.POLICY, details.nativeDetail() != null ? details.nativeDetail() : message)));
		}

		return super.map(call, result);
	}
}
