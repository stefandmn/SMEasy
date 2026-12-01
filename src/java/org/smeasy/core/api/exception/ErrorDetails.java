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
 * Context and native details of an error, carried by every {@link SMEasyException}.
 * All components are optional.
 *
 * @param connectorType connector type, e.g. <code>snow</code>
 * @param connectorName connector name from the configuration, e.g. <code>pdi</code>
 * @param operation     operation being executed, e.g. <code>create</code>
 * @param itemType      item type (table / form) involved
 * @param httpStatus    HTTP status code, <code>null</code> when not applicable
 * @param nativeCode    native error code (e.g. Remedy ARERR number)
 * @param nativeMessage native error message
 * @param nativeDetail  native error detail
 *
 * @serial exclude
 */
public record ErrorDetails(String connectorType, String connectorName, String operation, String itemType, Integer httpStatus,
						   String nativeCode, String nativeMessage, String nativeDetail) implements java.io.Serializable
{
	/** Details without any information. */
	public static final ErrorDetails EMPTY = new ErrorDetails(null, null, null, null, null, null, null, null);

	/**
	 * Create a builder for error details.
	 *
	 * @return new builder
	 */
	public static Builder builder()
	{
		return new Builder();
	}

	/**
	 * Builder of {@link ErrorDetails}.
	 */
	public static final class Builder
	{
		private String connectorType;
		private String connectorName;
		private String operation;
		private String itemType;
		private Integer httpStatus;
		private String nativeCode;
		private String nativeMessage;
		private String nativeDetail;

		private Builder()
		{
		}

		/**
		 * Set the connector type.
		 *
		 * @param connectorType connector type
		 * @return this builder
		 */
		public Builder connectorType(String connectorType)
		{
			this.connectorType = connectorType;
			return this;
		}

		/**
		 * Set the connector name.
		 *
		 * @param connectorName connector name
		 * @return this builder
		 */
		public Builder connectorName(String connectorName)
		{
			this.connectorName = connectorName;
			return this;
		}

		/**
		 * Set the operation.
		 *
		 * @param operation operation name
		 * @return this builder
		 */
		public Builder operation(String operation)
		{
			this.operation = operation;
			return this;
		}

		/**
		 * Set the item type.
		 *
		 * @param itemType item type name
		 * @return this builder
		 */
		public Builder itemType(String itemType)
		{
			this.itemType = itemType;
			return this;
		}

		/**
		 * Set the HTTP status.
		 *
		 * @param httpStatus HTTP status code
		 * @return this builder
		 */
		public Builder httpStatus(Integer httpStatus)
		{
			this.httpStatus = httpStatus;
			return this;
		}

		/**
		 * Set the native error code.
		 *
		 * @param nativeCode native error code
		 * @return this builder
		 */
		public Builder nativeCode(String nativeCode)
		{
			this.nativeCode = nativeCode;
			return this;
		}

		/**
		 * Set the native error message.
		 *
		 * @param nativeMessage native error message
		 * @return this builder
		 */
		public Builder nativeMessage(String nativeMessage)
		{
			this.nativeMessage = nativeMessage;
			return this;
		}

		/**
		 * Set the native error detail.
		 *
		 * @param nativeDetail native error detail
		 * @return this builder
		 */
		public Builder nativeDetail(String nativeDetail)
		{
			this.nativeDetail = nativeDetail;
			return this;
		}

		/**
		 * Build the error details.
		 *
		 * @return new error details
		 */
		public ErrorDetails build()
		{
			return new ErrorDetails(connectorType, connectorName, operation, itemType, httpStatus, nativeCode, nativeMessage, nativeDetail);
		}
	}
}
