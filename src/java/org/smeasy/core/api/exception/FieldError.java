package org.smeasy.core.api.exception;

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

/**
 * Validation error of one attribute, carried by {@link ValidationException}.
 *
 * @param attribute attribute name, <code>null</code> if the error is not related to a single attribute
 * @param reason    category of the error
 * @param message   error message
 *
 * @serial exclude
 */
public record FieldError(String attribute, Reason reason, String message) implements java.io.Serializable
{
	/**
	 * Category of a validation error.
	 */
	public enum Reason
	{
		/** A mandatory attribute has no value. */
		MANDATORY,

		/** A read-only attribute was written. */
		READ_ONLY,

		/** The value is not one of the allowed options. */
		INVALID_CHOICE,

		/** The value exceeds the maximum length. */
		MAX_LENGTH,

		/** The value was rejected by a platform policy (business rule, data policy, filter). */
		POLICY
	}
}
