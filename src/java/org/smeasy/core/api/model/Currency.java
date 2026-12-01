package org.smeasy.core.api.model;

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

import java.math.BigDecimal;

/**
 * Value of a currency attribute: an amount and its currency.
 *
 * @param amount amount
 * @param code   ISO 4217 currency code, <code>null</code> if unknown
 */
public record Currency(BigDecimal amount, String code)
{
	//nothing to specify here
}
