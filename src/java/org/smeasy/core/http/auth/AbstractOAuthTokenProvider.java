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

import org.smeasy.core.api.exception.AuthenticationException;
import org.smeasy.core.spi.AccessToken;
import org.smeasy.core.spi.TokenProvider;
import org.smeasy.core.spi.TokenStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Base of OAuth token providers: keeps the token in a {@link TokenStore} and renews it before expiry
 * (by default 60 seconds before). Only one thread obtains a new token at a time. Thread-safe.
 */
public abstract class AbstractOAuthTokenProvider implements TokenProvider
{
	private static final Logger log = LoggerFactory.getLogger(AbstractOAuthTokenProvider.class);

	/** Default margin before expiry at which the token is renewed. */
	public static final Duration DEFAULT_RENEWAL_MARGIN = Duration.ofSeconds(60);

	private final TokenStore store;
	private final String key;
	private final Duration margin;
	private final Clock clock;
	private final ReentrantLock lock = new ReentrantLock();
	private volatile AccessToken last;

	/**
	 * Create a provider.
	 *
	 * @param store  token store
	 * @param key    key of the token in the store
	 * @param margin renewal margin before expiry
	 * @param clock  clock used to check expiry
	 */
	protected AbstractOAuthTokenProvider(TokenStore store, String key, Duration margin, Clock clock)
	{
		this.store = Objects.requireNonNull(store, "store");
		this.key = Objects.requireNonNull(key, "key");
		this.margin = margin != null ? margin : DEFAULT_RENEWAL_MARGIN;
		this.clock = clock != null ? clock : Clock.systemUTC();
	}

	@Override
	public AccessToken token()
	{
		AccessToken cached = valid(store.get(key).orElse(null));
		if (cached != null) return cached;

		lock.lock();
		try
		{
			cached = valid(store.get(key).orElse(null));
			if (cached != null) return cached;

			AccessToken token = obtain(last);
			store.put(key, token);
			log.debug("OAuth token {} for {}, expires at {}", last == null ? "obtained" : "renewed", key, token.expiresAt());
			last = token;

			return token;
		}
		finally
		{
			lock.unlock();
		}
	}

	@Override
	public void invalidate()
	{
		log.debug("OAuth token for {} invalidated", key);
		store.remove(key);
	}

	/**
	 * Obtain a new token from the authorization server.
	 *
	 * @param previous last token obtained by this provider (possibly expired or rejected), <code>null</code> if none;
	 *                 its refresh token may be used
	 * @return new token
	 * @throws AuthenticationException if no token can be obtained
	 */
	protected abstract AccessToken obtain(AccessToken previous);

	/**
	 * Get the clock used to check expiry.
	 *
	 * @return clock
	 */
	protected Clock clock()
	{
		return clock;
	}

	private AccessToken valid(AccessToken token)
	{
		return token != null && !token.expiresWithin(clock.instant(), margin) ? token : null;
	}
}
