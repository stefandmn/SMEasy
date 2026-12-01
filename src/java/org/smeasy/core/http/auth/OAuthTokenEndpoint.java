package org.smeasy.core.http.auth;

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
import org.smeasy.core.api.exception.AuthenticationException;
import org.smeasy.core.api.exception.ErrorDetails;
import org.smeasy.core.api.exception.SMEasyException;
import org.smeasy.core.http.HttpBody;
import org.smeasy.core.http.HttpCall;
import org.smeasy.core.http.HttpResult;
import org.smeasy.core.http.HttpTransport;
import org.smeasy.core.http.Json;
import org.smeasy.core.spi.AccessToken;

import java.net.URI;
import java.time.Clock;
import java.util.Map;
import java.util.Objects;

/**
 * OAuth 2.0 token endpoint: posts a form-urlencoded grant and parses the JSON token response
 * (<code>access_token</code>, <code>token_type</code>, <code>expires_in</code>, <code>refresh_token</code>).
 * Error responses become {@link AuthenticationException} carrying the OAuth <code>error</code> and
 * <code>error_description</code>.
 */
public final class OAuthTokenEndpoint
{
	private final HttpTransport transport;
	private final URI tokenUrl;
	private final Clock clock;

	/**
	 * Create an endpoint.
	 *
	 * @param transport transport without authentication
	 * @param tokenUrl  absolute token endpoint URL
	 * @param clock     clock used to compute expiry
	 */
	public OAuthTokenEndpoint(HttpTransport transport, URI tokenUrl, Clock clock)
	{
		this.transport = Objects.requireNonNull(transport, "transport");
		this.tokenUrl = Objects.requireNonNull(tokenUrl, "tokenUrl");
		this.clock = clock != null ? clock : Clock.systemUTC();
	}

	/**
	 * Get the token endpoint URL.
	 *
	 * @return token URL
	 */
	public URI tokenUrl()
	{
		return tokenUrl;
	}

	/**
	 * Request a token.
	 *
	 * @param form grant fields (<code>grant_type</code>, <code>client_id</code>, ...); <code>null</code> values are skipped
	 * @return access token
	 * @throws AuthenticationException if the server rejects the grant or answers without a token
	 */
	public AccessToken request(Map<String, String> form)
	{
		HttpCall call = HttpCall.builder("POST", tokenUrl, tokenUrl.toString())
				.body(HttpBody.ofForm(form))
				.idempotent(true)
				.throwOnError(false)
				.context("token", null)
				.build();

		HttpResult result = transport.execute(call);
		JsonNode json = parse(result);

		if (!result.isSuccess() || Json.text(json, "access_token") == null)
		{
			String error = Json.text(json, "error");
			String description = Json.text(json, "error_description");

			throw new AuthenticationException("OAuth token request failed", ErrorDetails.builder()
					.connectorType(transport.config().type()).connectorName(transport.config().name()).operation("token")
					.httpStatus(result.status()).nativeCode(error)
					.nativeMessage(description != null ? description : error).build());
		}

		String expiresIn = Json.text(json, "expires_in");

		return new AccessToken(Json.text(json, "access_token"), Json.text(json, "token_type"),
				expiresIn != null ? clock.instant().plusSeconds(Long.parseLong(expiresIn.trim())) : null,
				Json.text(json, "refresh_token"));
	}

	private static JsonNode parse(HttpResult result)
	{
		try
		{
			return Json.parse(result.body());
		}
		catch (SMEasyException e)
		{
			return null;
		}
	}
}
