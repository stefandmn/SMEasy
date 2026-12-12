package org.smeasy.helix.impl;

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
import org.smeasy.core.api.exception.ConflictException;
import org.smeasy.core.api.exception.ErrorDetails;
import org.smeasy.core.api.exception.FieldError;
import org.smeasy.core.api.exception.ItemNotFoundException;
import org.smeasy.core.api.exception.ItemTypeNotFoundException;
import org.smeasy.core.api.exception.SMEasyException;
import org.smeasy.core.api.exception.ValidationException;
import org.smeasy.core.http.HttpCall;
import org.smeasy.core.http.HttpResult;
import org.smeasy.core.http.Json;
import org.smeasy.core.http.errors.DefaultHttpErrorMapper;
import org.smeasy.helix.HelixConnector;

import java.util.List;
import java.util.Set;

/**
 * Maps AR REST errors. The body is a JSON array of AR status messages
 * (<code>[{"messageType":"ERROR","messageNumber":302,"messageText":"...","appendedText":"..."}]</code>,
 * <code>messageAppendedText</code> in the documentation);
 * the first error gives the native code (the AR message number), text and appended text.
 * <ul>
 * 	<li>302 (entry does not exist), or 404 on a record operation: {@link ItemNotFoundException};</li>
 * 	<li>303 (form does not exist): {@link ItemTypeNotFoundException};</li>
 * 	<li>307, 326 (required field): {@link ValidationException} with {@link FieldError.Reason#MANDATORY};</li>
 * 	<li>382 (unique index violation): {@link ConflictException};</li>
 * 	<li>10000 and above (message raised by a filter): {@link ValidationException} with {@link FieldError.Reason#POLICY};</li>
 * 	<li>everything else by HTTP status.</li>
 * </ul>
 * To verify on a server: HTTP status and message number of each case.
 */
public final class HelixErrorMapper extends DefaultHttpErrorMapper
{
	private static final Set<String> RECORD_OPERATIONS = Set.of("read", "update", "delete", "updateIf");

	/**
	 * Create the mapper.
	 *
	 * @param connector connector name
	 */
	public HelixErrorMapper(String connector)
	{
		super(HelixConnector.TYPE, connector);
	}

	@Override
	public SMEasyException map(HttpCall call, HttpResult result)
	{
		ErrorDetails details = details(call, result);
		int number = number(details.nativeCode());
		String text = details.nativeMessage() != null ? details.nativeMessage() : "";

		if (number == 302 || (result.status() == 404 && RECORD_OPERATIONS.contains(call.operation()))) return new ItemNotFoundException("Entry not found", details);
		if (number == 303) return new ItemTypeNotFoundException("Form not found", details);
		if (number == 307 || number == 326)
		{
			return new ValidationException("Required field missing", details,
					List.of(new FieldError(details.nativeDetail(), FieldError.Reason.MANDATORY, text)));
		}
		if (number == 382) return new ConflictException("Unique index violation", details);
		if (number >= 10000) return new ValidationException("Operation rejected by a filter", details, List.of(new FieldError(null, FieldError.Reason.POLICY, text)));

		return super.map(call, result);
	}

	@Override
	protected ErrorDetails details(HttpCall call, HttpResult result)
	{
		JsonNode error = error(result);
		if (error == null) return super.details(call, result);

		return ErrorDetails.builder()
				.connectorType(HelixConnector.TYPE)
				.connectorName(super.details(call, result).connectorName())
				.operation(call.operation())
				.itemType(call.itemType())
				.httpStatus(result.status())
				.nativeCode(Json.text(error, "messageNumber"))
				.nativeMessage(text(Json.text(error, "messageNumber"), Json.text(error, "messageText"), appended(error)))
				.nativeDetail(appended(error))
				.build();
	}

	/**
	 * The message as AR shows it: <code>ARERR 8790 Unknown system error: appended text</code>, so that the number and
	 * the appended text are in the exception message too (the parts stay in the code and detail of the details).
	 */
	private static String text(String number, String text, String appended)
	{
		StringBuilder message = new StringBuilder();
		if (number != null && !number.isBlank()) message.append("ARERR ").append(number.trim());
		if (text != null && !text.isBlank()) message.append(message.length() > 0 ? " " : "").append(text.trim());
		if (appended != null && !appended.isBlank()) message.append(message.length() > 0 ? ": " : "").append(appended.trim());
		return message.length() > 0 ? message.toString() : null;
	}

	/**
	 * The appended text: <code>appendedText</code> on a Helix server (verified 2026-12-12), <code>messageAppendedText</code>
	 * in the AR REST documentation.
	 */
	private static String appended(JsonNode error)
	{
		String text = Json.text(error, "appendedText");
		return text != null ? text : Json.text(error, "messageAppendedText");
	}

	private static int number(String code)
	{
		try
		{
			return code != null ? Integer.parseInt(code.trim()) : 0;
		}
		catch (NumberFormatException e)
		{
			return 0;
		}
	}

	/**
	 * Get the text of the first AR error of a response, or its body.
	 *
	 * @param result response
	 * @return message, <code>null</code> if the body is empty
	 */
	static String message(HttpResult result)
	{
		JsonNode error = error(result);
		if (error != null) return Json.text(error, "messageText");

		String text = result.bodyAsString().trim();
		return text.isEmpty() ? null : text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) + "..." : text;
	}

	private static JsonNode error(HttpResult result)
	{
		if (result.body().length == 0 || result.body()[0] != '[') return null;

		try
		{
			JsonNode messages = Json.parse(result.body());
			for (JsonNode message : messages)
			{
				if (!"WARNING".equals(Json.text(message, "messageType")) && !"OK".equals(Json.text(message, "messageType"))) return message;
			}
			return messages.size() > 0 ? messages.get(0) : null;
		}
		catch (SMEasyException e)
		{
			return null;
		}
	}
}
