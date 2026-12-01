package org.smeasy.core.http.errors;

/*
 * Copyright (c) 2026-2027 SMEasy Runtime
 *
 * This library, SMEasy Runtime and API for ServiceNow and BMC Helix/Remedy,
 * is free software ("Licensed Software"); you can redistribute it and/or modify it under the
 * terms of the GNU Lesser General Public License as published by the Free Software Foundation;
 * either version 2.1 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * including but not limited to, the implied warranty of MERCHANTABILITY, NONINFRINGEMENT,
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public License for more details.
 */

import com.fasterxml.jackson.databind.JsonNode;
import org.smeasy.core.api.exception.AccessDeniedException;
import org.smeasy.core.api.exception.AuthenticationException;
import org.smeasy.core.api.exception.ConflictException;
import org.smeasy.core.api.exception.ConnectorTimeoutException;
import org.smeasy.core.api.exception.ErrorDetails;
import org.smeasy.core.api.exception.NotFoundException;
import org.smeasy.core.api.exception.RateLimitException;
import org.smeasy.core.api.exception.SMEasyException;
import org.smeasy.core.api.exception.ServerException;
import org.smeasy.core.api.exception.ValidationException;
import org.smeasy.core.http.HttpCall;
import org.smeasy.core.http.HttpResult;
import org.smeasy.core.http.Json;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * Generic mapping of HTTP error statuses:
 *
 * <table border="1">
 * 	<caption>Status mapping</caption>
 * 	<tr><td><b>400, 422</b></td><td>{@link ValidationException}</td></tr>
 * 	<tr><td><b>401</b></td><td>{@link AuthenticationException}</td></tr>
 * 	<tr><td><b>403</b></td><td>{@link AccessDeniedException}</td></tr>
 * 	<tr><td><b>404</b></td><td>{@link NotFoundException}</td></tr>
 * 	<tr><td><b>408</b></td><td>{@link ConnectorTimeoutException} (retryable)</td></tr>
 * 	<tr><td><b>409, 412</b></td><td>{@link ConflictException}</td></tr>
 * 	<tr><td><b>429</b></td><td>{@link RateLimitException} with <code>Retry-After</code> (retryable)</td></tr>
 * 	<tr><td><b>5xx</b></td><td>{@link ServerException} (retryable for 503)</td></tr>
 * </table>
 * <p>
 * The native message is taken from common JSON error shapes (<code>error.message</code>, <code>message</code>,
 * <code>error_description</code>), else from the body text. Adapters extend this class to recognise their errors.
 */
public class DefaultHttpErrorMapper implements HttpErrorMapper
{
	/** Maximum length of a non-JSON body kept as native message. */
	protected static final int MAX_TEXT = 500;

	private final String connectorType;
	private final String connectorName;

	/**
	 * Create a mapper.
	 *
	 * @param connectorType connector type, for error reporting
	 * @param connectorName connector name, for error reporting
	 */
	public DefaultHttpErrorMapper(String connectorType, String connectorName)
	{
		this.connectorType = connectorType;
		this.connectorName = connectorName;
	}

	@Override
	public SMEasyException map(HttpCall call, HttpResult result)
	{
		ErrorDetails details = details(call, result);
		int status = result.status();

		switch (status)
		{
			case 400:
			case 422:
				return new ValidationException("Invalid request", details, List.of());
			case 401:
				return new AuthenticationException("Authentication failed", details);
			case 403:
				return new AccessDeniedException("Access denied", details);
			case 404:
				return new NotFoundException("Not found", details);
			case 408:
				return new ConnectorTimeoutException("Request timeout", details);
			case 409:
			case 412:
				return new ConflictException("Conflict", details);
			case 429:
				return new RateLimitException("Too many requests", details, retryAfter(result), null);
			default:
				return status >= 500 ? new ServerException("Server error", details) : new SMEasyException("Unexpected HTTP status", details);
		}
	}

	/**
	 * Build the error details of a response.
	 *
	 * @param call   call that failed
	 * @param result error response
	 * @return error details
	 */
	protected ErrorDetails details(HttpCall call, HttpResult result)
	{
		JsonNode json = json(result);

		return ErrorDetails.builder()
				.connectorType(connectorType)
				.connectorName(connectorName)
				.operation(call.operation())
				.itemType(call.itemType())
				.httpStatus(result.status())
				.nativeMessage(json != null ? nativeMessage(json) : text(result))
				.nativeDetail(json != null ? nativeDetail(json) : null)
				.build();
	}

	/**
	 * Extract the native message from a JSON error body.
	 *
	 * @param json error body
	 * @return native message, <code>null</code> if not found
	 */
	protected String nativeMessage(JsonNode json)
	{
		JsonNode error = json.get("error");
		if (error != null && error.isObject() && Json.text(error, "message") != null) return Json.text(error, "message");
		if (Json.text(json, "error_description") != null) return Json.text(json, "error_description");
		if (Json.text(json, "message") != null) return Json.text(json, "message");
		if (error != null && error.isTextual()) return error.asText();

		return null;
	}

	/**
	 * Extract the native detail from a JSON error body.
	 *
	 * @param json error body
	 * @return native detail, <code>null</code> if not found
	 */
	protected String nativeDetail(JsonNode json)
	{
		JsonNode error = json.get("error");
		if (error != null && error.isObject() && Json.text(error, "detail") != null) return Json.text(error, "detail");

		return Json.text(json, "detail");
	}

	/**
	 * Parse the <code>Retry-After</code> header (seconds or HTTP date).
	 *
	 * @param result response
	 * @return delay, <code>null</code> if absent or invalid
	 */
	protected static Duration retryAfter(HttpResult result)
	{
		String value = result.header("Retry-After").map(String::trim).orElse(null);
		if (value == null || value.isEmpty()) return null;

		try
		{
			if (value.chars().allMatch(Character::isDigit)) return Duration.ofSeconds(Long.parseLong(value));

			Duration delay = Duration.between(Instant.now(), ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant());
			return delay.isNegative() ? Duration.ZERO : delay;
		}
		catch (NumberFormatException | DateTimeParseException e)
		{
			return null;
		}
	}

	private static JsonNode json(HttpResult result)
	{
		String type = result.contentType();
		if (result.body().length == 0 || type == null || !type.toLowerCase().contains("json")) return null;

		try
		{
			JsonNode json = Json.parse(result.body());
			return json.isObject() ? json : null;
		}
		catch (SMEasyException e)
		{
			return null;
		}
	}

	private static String text(HttpResult result)
	{
		String text = result.bodyAsString().strip();
		if (text.isEmpty()) return null;

		return text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) + "..." : text;
	}
}
