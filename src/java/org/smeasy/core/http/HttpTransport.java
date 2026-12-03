package org.smeasy.core.http;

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
import org.smeasy.core.api.config.ConnectorConfig;
import org.smeasy.core.api.config.RetryPolicy;
import org.smeasy.core.api.exception.ConnectivityException;
import org.smeasy.core.api.exception.ConnectorTimeoutException;
import org.smeasy.core.api.exception.ErrorDetails;
import org.smeasy.core.api.exception.RateLimitException;
import org.smeasy.core.api.exception.SMEasyException;
import org.smeasy.core.http.auth.BearerAuthProvider;
import org.smeasy.core.http.errors.HttpErrorMapper;
import org.smeasy.core.spi.AuthProvider;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Objects;

/**
 * HTTP transport of a connector, over the JDK {@link HttpClient}. It adds authentication, default headers and
 * timeouts, maps errors to the {@link SMEasyException} hierarchy and retries automatically:
 * <ul>
 * 	<li>only retryable errors (connectivity, timeout, 408, 429, 503) of calls that are safe to repeat
 * 	({@link HttpCall#isRetryable()}: retry enabled, idempotent, repeatable body) are retried, following the
 * 	connector {@link RetryPolicy}; <code>Retry-After</code> is honoured;</li>
 * 	<li>a 401 with a token-based authentication invalidates the token and repeats the call once.</li>
 * </ul>
 * Instances are thread-safe.
 */
public final class HttpTransport
{
	private static final Logger log = LoggerFactory.getLogger(HttpTransport.class);

	/** Pause between attempts; replaced in tests. */
	@FunctionalInterface
	interface Sleeper
	{
		void sleep(Duration delay) throws InterruptedException;
	}

	private final HttpClient client;
	private final ConnectorConfig config;
	private final AuthProvider auth;
	private final HttpErrorMapper mapper;
	private final Sleeper sleeper;

	/**
	 * Create a transport.
	 *
	 * @param client HTTP client, shared by the transports of a connector (see {@link HttpClients})
	 * @param config connector configuration (base URL, timeout, retry policy)
	 * @param auth   authentication, <code>null</code> for unauthenticated calls (e.g. token endpoint)
	 * @param mapper error mapper
	 */
	public HttpTransport(HttpClient client, ConnectorConfig config, AuthProvider auth, HttpErrorMapper mapper)
	{
		this(client, config, auth, mapper, delay -> Thread.sleep(delay.toMillis()));
	}

	HttpTransport(HttpClient client, ConnectorConfig config, AuthProvider auth, HttpErrorMapper mapper, Sleeper sleeper)
	{
		this.client = Objects.requireNonNull(client, "client");
		this.config = Objects.requireNonNull(config, "config");
		this.auth = auth;
		this.mapper = Objects.requireNonNull(mapper, "mapper");
		this.sleeper = sleeper;
	}

	/**
	 * Get a transport sharing the same client, configuration and error mapper, with another authentication.
	 *
	 * @param auth authentication, <code>null</code> for unauthenticated calls
	 * @return new transport
	 */
	public HttpTransport withAuth(AuthProvider auth)
	{
		return new HttpTransport(client, config, auth, mapper, sleeper);
	}

	/**
	 * Get the connector configuration.
	 *
	 * @return configuration
	 */
	public ConnectorConfig config()
	{
		return config;
	}

	/**
	 * Start building a call relative to the connector base URL.
	 *
	 * @param method HTTP method
	 * @param path   path relative to the base URL
	 * @return call builder
	 */
	public HttpCall.Builder call(String method, String path)
	{
		return HttpCall.builder(method, config.url(), path);
	}

	/**
	 * Execute a call and read the whole response body.
	 *
	 * @param call call
	 * @return response; an error response only if {@link HttpCall#throwOnError()} is <code>false</code>
	 * @throws SMEasyException on connectivity errors, timeouts and (by default) error responses
	 */
	public HttpResult execute(HttpCall call)
	{
		Outcome outcome = send(call);
		if (outcome.error() != null) return outcome.error();

		HttpResponse<InputStream> response = outcome.response();
		HttpResult result = new HttpResult(response.statusCode(), response.headers().map(), readAll(call, response.body()));
		trace(call, result);
		return result;
	}

	/**
	 * Execute a call and stream the response body. Error responses are always thrown.
	 *
	 * @param call call
	 * @return successful response with an open body stream; the caller must close it
	 * @throws SMEasyException on connectivity errors, timeouts and error responses
	 */
	public HttpStreamResult executeStream(HttpCall call)
	{
		HttpCall checked = call.throwOnError() ? call : new HttpCall(call.method(), call.uri(), call.headers(), call.body(),
				call.timeout(), call.idempotent(), call.retryEnabled(), true, call.operation(), call.itemType());

		HttpResponse<InputStream> response = send(checked).response();
		if (log.isTraceEnabled())
		{
			log.trace("[{}] {} {} <- {} {} body {}", config.name(), call.method(), HttpLog.url(call.uri()), response.statusCode(),
					HttpLog.headers(response.headers().map()), "[stream, not shown]");
		}
		return new HttpStreamResult(response.statusCode(), response.headers().map(), response.body());
	}

	/** Result of {@link #send}: a successful response, or an error response returned instead of thrown. */
	private record Outcome(HttpResponse<InputStream> response, HttpResult error)
	{
	}

	private Outcome send(HttpCall call)
	{
		RetryPolicy policy = config.retry();
		int maxAttempts = call.isRetryable() ? policy.maxAttempts() : 1;
		Duration backoff = policy.initialBackoff();
		boolean authRenewed = false;

		for (int attempt = 1; ; attempt++)
		{
			SMEasyException failure;
			long start = System.nanoTime();

			try
			{
				HttpRequest request = request(call);
				if (log.isTraceEnabled()) trace(call, request);

				HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
				int status = response.statusCode();

				log.debug("[{}] {} {} -> {} ({} ms)", config.name(), call.method(), HttpLog.url(call.uri()), status, (System.nanoTime() - start) / 1_000_000);

				if (status >= 200 && status < 300) return new Outcome(response, null);

				if (status == 401 && !authRenewed && auth instanceof BearerAuthProvider && (call.body() == null || call.body().isRepeatable()))
				{
					log.debug("{} {}: 401, renewing token and repeating the call once", call.method(), call);
					response.body().close();
					auth.invalidate();
					authRenewed = true;
					attempt--;
					continue;
				}

				HttpResult result = new HttpResult(status, response.headers().map(), readAll(call, response.body()));
				trace(call, result);
				failure = mapper.map(call, result);
				log.debug("[{}] {} {}: HTTP {} -> {}: {}", config.name(), call.method(), HttpLog.url(call.uri()), status,
						failure.getClass().getSimpleName(), failure.getMessage());

				if (!failure.isRetryable() || attempt >= maxAttempts)
				{
					if (call.throwOnError()) throw failure;
					return new Outcome(null, result);
				}
			}
			catch (HttpTimeoutException e)
			{
				failure = new ConnectorTimeoutException("Timeout after " + timeout(call).toMillis() + " ms", details(call), e);
			}
			catch (IOException e)
			{
				failure = new ConnectivityException("Connection failed: " + e, details(call), e);
			}
			catch (InterruptedException e)
			{
				Thread.currentThread().interrupt();
				throw new SMEasyException("Interrupted", details(call), e);
			}

			if (!failure.isRetryable() || attempt >= maxAttempts) throw failure;

			Duration retryAfter = failure instanceof RateLimitException ? ((RateLimitException) failure).getRetryAfter() : null;
			Duration delay = retryAfter != null ? retryAfter : backoff;
			log.warn("{} {}: attempt {}/{} failed ({}), retrying in {} ms", call.method(), call, attempt, maxAttempts,
					failure.getBaseMessage(), delay.toMillis());

			pause(call, delay);
			backoff = Duration.ofMillis((long) (backoff.toMillis() * policy.multiplier()));
		}
	}

	/**
	 * Log a request at TRACE: URL, headers as sent (the authorization added) and body, secrets masked.
	 */
	private void trace(HttpCall call, HttpRequest request)
	{
		String body = "[none]";
		if (call.body() != null) body = HttpLog.body(call.body().peek(HttpLog.MAX_BODY + 1), call.body().length(), call.body().contentType());

		log.trace("[{}] {} {} -> headers {} body {}", config.name(), call.method(), HttpLog.url(call.uri()), HttpLog.headers(request.headers().map()), body);
	}

	/**
	 * Log a response read at TRACE: status, headers and body, secrets masked.
	 */
	private void trace(HttpCall call, HttpResult result)
	{
		if (!log.isTraceEnabled()) return;

		String type = result.header("Content-Type").orElse(null);
		log.trace("[{}] {} {} <- {} headers {} body {}", config.name(), call.method(), HttpLog.url(call.uri()), result.status(),
				HttpLog.headers(result.headers()), HttpLog.body(result.body(), result.body().length, type));
	}

	private HttpRequest request(HttpCall call)
	{
		HttpRequest.Builder builder = HttpRequest.newBuilder(call.uri()).timeout(timeout(call));

		call.headers().forEach((name, values) -> values.forEach(value -> builder.header(name, value)));
		if (!Headers.first(call.headers(), "Accept").isPresent()) builder.header("Accept", HttpBody.JSON);
		if (auth != null) builder.header("Authorization", auth.authorization());

		if (call.body() != null)
		{
			if (call.body().contentType() != null && !Headers.first(call.headers(), "Content-Type").isPresent())
			{
				builder.header("Content-Type", call.body().contentType());
			}
			builder.method(call.method(), call.body().publisher());
		}
		else builder.method(call.method(), HttpRequest.BodyPublishers.noBody());

		return builder.build();
	}

	private Duration timeout(HttpCall call)
	{
		return call.timeout() != null ? call.timeout() : config.timeout();
	}

	private ErrorDetails details(HttpCall call)
	{
		return ErrorDetails.builder().connectorType(config.type()).connectorName(config.name())
				.operation(call.operation()).itemType(call.itemType()).build();
	}

	private void pause(HttpCall call, Duration delay)
	{
		try
		{
			if (!delay.isZero()) sleeper.sleep(delay);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new SMEasyException("Interrupted while waiting to retry", details(call), e);
		}
	}

	private byte[] readAll(HttpCall call, InputStream body)
	{
		try (InputStream in = body)
		{
			return in.readAllBytes();
		}
		catch (HttpTimeoutException e)
		{
			throw new ConnectorTimeoutException("Timeout while reading the response", details(call), e);
		}
		catch (IOException e)
		{
			throw new ConnectivityException("Cannot read the response: " + e, details(call), e);
		}
	}
}
