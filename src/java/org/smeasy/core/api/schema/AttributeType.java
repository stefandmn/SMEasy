package org.smeasy.core.api.schema;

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

import org.smeasy.core.api.model.AttachmentAttribute;
import org.smeasy.core.api.model.CoreItem;
import org.smeasy.core.api.model.Currency;

/**
 * Portable type of an attribute, independent of the native type used by the platform.
 * <p>
 * Each type has a fixed Java representation, used by the typed getters of
 * {@link CoreItem}:
 *
 * <table border="1">
 * 	<caption>Java representation</caption>
 * 	<tr><td><b>TEXT, JOURNAL, REFERENCE, UNKNOWN</b></td><td>{@link String} (a reference holds the identifier of the
 * 	referenced item; its display value is {@link org.smeasy.core.api.model.Attribute#getDisplayValue()}, its target
 * 	type {@link AttributeDefinition#referenceTarget()})</td></tr>
 * 	<tr><td><b>INTEGER</b></td><td>{@link Long}</td></tr>
 * 	<tr><td><b>DECIMAL</b></td><td>{@link java.math.BigDecimal}</td></tr>
 * 	<tr><td><b>BOOLEAN</b></td><td>{@link Boolean}</td></tr>
 * 	<tr><td><b>DATE / TIME / DATETIME</b></td><td>{@link java.time.LocalDate} / {@link java.time.LocalTime} / {@link java.time.Instant} (UTC)</td></tr>
 * 	<tr><td><b>DURATION</b></td><td>{@link java.time.Duration}</td></tr>
 * 	<tr><td><b>LIST</b></td><td>{@code List<String>}</td></tr>
 * 	<tr><td><b>CURRENCY</b></td><td>{@link Currency}</td></tr>
 * 	<tr><td><b>ATTACHMENT</b></td><td>{@link AttachmentAttribute}</td></tr>
 * </table>
 * <p>
 * Attributes having a list of options keep their base type (e.g. an integer <code>state</code>) and expose the
 * options through {@link AttributeDefinition.EnumSpec}.
 */
public enum AttributeType
{
	/** Free text. */
	TEXT,

	/** Integer number, represented as {@link Long}. */
	INTEGER,

	/** Decimal number, represented as {@link java.math.BigDecimal}. */
	DECIMAL,

	/** Boolean flag. */
	BOOLEAN,

	/** Calendar date without time. */
	DATE,

	/** Time of day without date. */
	TIME,

	/** Date and time, represented as an {@link java.time.Instant} in UTC. */
	DATETIME,

	/** Time interval. */
	DURATION,

	/** Reference to another item: the value is the identifier of the referenced item. */
	REFERENCE,

	/** List of values (for example a list of references). */
	LIST,

	/** Amount of money with currency. */
	CURRENCY,

	/** Journal (work notes, comments); append-only on write. */
	JOURNAL,

	/** Attachment (file) attribute. */
	ATTACHMENT,

	/** Native type that has no portable equivalent; handled as text. */
	UNKNOWN
}
