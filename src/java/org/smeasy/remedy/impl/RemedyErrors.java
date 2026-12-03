package org.smeasy.remedy.impl;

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
import com.bmc.arsys.api.ARException;
import com.bmc.arsys.api.Constants;
import com.bmc.arsys.api.StatusInfo;
import org.smeasy.core.api.exception.AuthenticationException;
import org.smeasy.core.api.exception.ConflictException;
import org.smeasy.core.api.exception.ConnectivityException;
import org.smeasy.core.api.exception.ConnectorTimeoutException;
import org.smeasy.core.api.exception.ErrorDetails;
import org.smeasy.core.api.exception.FieldError;
import org.smeasy.core.api.exception.ItemNotFoundException;
import org.smeasy.core.api.exception.ItemTypeNotFoundException;
import org.smeasy.core.api.exception.SMEasyException;
import org.smeasy.core.api.exception.ServerException;
import org.smeasy.core.api.exception.ValidationException;
import org.smeasy.remedy.RemedyConnector;

import java.util.List;

/**
 * Maps the {@link ARException}s of the AR Java API. The first error of the status list gives the native code
 * (the AR message number), text and appended text.
 * <ul>
 * 	<li>302 (entry does not exist): {@link ItemNotFoundException};</li>
 * 	<li>303 (form does not exist): {@link ItemTypeNotFoundException};</li>
 * 	<li>307, 326 (required field): {@link ValidationException} with {@link FieldError.Reason#MANDATORY};</li>
 * 	<li>382 (unique index violation): {@link ConflictException};</li>
 * 	<li>623, 624 (authentication failed, user unknown): {@link AuthenticationException};</li>
 * 	<li>90, 91 (no connection to the server, RPC failed): {@link ConnectivityException} (retryable);</li>
 * 	<li>92, 93, 94 (timeouts): {@link ConnectorTimeoutException};</li>
 * 	<li>10000 and above (message raised by a filter): {@link ValidationException} with {@link FieldError.Reason#POLICY};</li>
 * 	<li>everything else: {@link ServerException}.</li>
 * </ul>
 * To verify on a server: the numbers of the authentication, connection and timeout errors.
 */
public final class RemedyErrors
{
	private static final Logger log = LoggerFactory.getLogger(RemedyErrors.class);

	private final String connector;

	/**
	 * Create the mapper.
	 *
	 * @param connector connector name
	 */
	public RemedyErrors(String connector)
	{
		this.connector = connector;
	}

	/**
	 * Map an AR exception.
	 *
	 * @param e         AR exception
	 * @param operation operation, e.g. <code>read</code>
	 * @param form      form name, <code>null</code> if none
	 * @return exception to throw
	 */
	public SMEasyException map(ARException e, String operation, String form)
	{
		StatusInfo status = status(e);
		long number = status != null ? status.getMessageNum() : 0;
		String text = status != null && status.getMessageText() != null ? status.getMessageText() : String.valueOf(e.getMessage());

		ErrorDetails details = ErrorDetails.builder()
				.connectorType(RemedyConnector.TYPE)
				.connectorName(connector)
				.operation(operation)
				.itemType(form)
				.nativeCode(status != null ? String.valueOf(number) : null)
				.nativeMessage(text)
				.nativeDetail(status != null ? status.getAppendedText() : null)
				.build();
		log.debug("[{}] {} {}: AR error {} {}", connector, operation, form != null ? form : "", number, text);

		if (number == 302) return new ItemNotFoundException("Entry not found", details, e);
		if (number == 303) return new ItemTypeNotFoundException("Form not found", details, e);
		if (number == 307 || number == 326)
		{
			return new ValidationException("Required field missing", details,
					List.of(new FieldError(details.nativeDetail(), FieldError.Reason.MANDATORY, text)), e);
		}
		if (number == 382) return new ConflictException("Unique index violation", details, null, null, e);
		if (number == 623 || number == 624) return new AuthenticationException("Authentication failed", details, e);
		if (number == 90 || number == 91) return new ConnectivityException("No connection to the AR server", details, e);
		if (number >= 92 && number <= 94) return new ConnectorTimeoutException("AR server timeout", details, e);
        if (number >= 10000) return new ValidationException("Operation rejected by a filter", details, List.of(new FieldError(null, FieldError.Reason.POLICY, text)), e);


		return new ServerException("AR error " + number + ": " + text, details, e);
	}

	private static StatusInfo status(ARException e)
	{
		List<StatusInfo> statuses = e.getLastStatus();
		if (statuses == null || statuses.isEmpty()) return null;

		for (StatusInfo status : statuses)
		{
			if (status.getMessageType() >= Constants.AR_RETURN_ERROR) return status;
		}

		return statuses.get(0);
	}
}
