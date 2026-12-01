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

import org.smeasy.core.api.exception.SMEasyException;
import org.smeasy.core.http.HttpCall;
import org.smeasy.core.http.HttpResult;

/**
 * Maps an error response to an exception of the {@link SMEasyException} hierarchy. Each adapter may provide its
 * own mapper to recognise platform-specific errors; {@link DefaultHttpErrorMapper} handles the generic cases.
 */
@FunctionalInterface
public interface HttpErrorMapper
{
	/**
	 * Map an error response.
	 *
	 * @param call   call that failed
	 * @param result error response (status not 2xx)
	 * @return exception to throw
	 */
	SMEasyException map(HttpCall call, HttpResult result);
}
