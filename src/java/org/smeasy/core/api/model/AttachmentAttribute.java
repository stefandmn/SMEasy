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

import org.smeasy.core.api.schema.AttributeDefinition;

import java.time.Instant;

/**
 * Attachment of an item, modelled as a special attribute. Its value is the file name.
 * <p>
 * On Remedy attachments are real form fields (slots); on ServiceNow they live in <code>sys_attachment</code>
 * and are exposed with synthetic names <code>attachment:&lt;sys_id&gt;</code>. New attachments, not yet
 * saved, are named <code>attachment:new:&lt;n&gt;</code>.
 */
public class AttachmentAttribute extends Attribute
{
	private final String attachmentId;
	private final String fileName;
	private final String contentType;
	private final long size;
	private final Instant createdOn;
	private final String createdBy;
	private final AttachmentContent content;
	private boolean removed;

	/**
	 * Create an attachment attribute. Used by connectors for stored attachments; the application adds new
	 * attachments with {@link CoreItem#addAttachment(String, AttachmentContent)}.
	 *
	 * @param name         attribute name
	 * @param definition   attribute definition, <code>null</code> if not available
	 * @param attachmentId native attachment identifier, <code>null</code> for a new attachment
	 * @param fileName     file name
	 * @param contentType  content type
	 * @param size         size in bytes, <code>-1</code> if unknown
	 * @param createdOn    creation time, <code>null</code> for a new attachment
	 * @param createdBy    creator, <code>null</code> for a new attachment
	 * @param content      content (lazy on read)
	 */
	public AttachmentAttribute(String name, AttributeDefinition definition, String attachmentId, String fileName,
							   String contentType, long size, Instant createdOn, String createdBy, AttachmentContent content)
	{
		super(name, definition);
		this.attachmentId = attachmentId;
		this.fileName = fileName;
		this.contentType = contentType;
		this.size = size;
		this.createdOn = createdOn;
		this.createdBy = createdBy;
		this.content = content;

		load(fileName, fileName);
	}

	/**
	 * Get the native attachment identifier.
	 *
	 * @return identifier, <code>null</code> for a new attachment
	 */
	public String getAttachmentId()
	{
		return attachmentId;
	}

	/**
	 * Check if the attachment was not yet saved.
	 *
	 * @return <code>true</code> for a new attachment
	 */
	public boolean isNew()
	{
		return attachmentId == null;
	}

	/**
	 * Get the file name.
	 *
	 * @return file name
	 */
	public String getFileName()
	{
		return fileName;
	}

	/**
	 * Get the content type.
	 *
	 * @return content type
	 */
	public String getContentType()
	{
		return contentType;
	}

	/**
	 * Get the size of the content.
	 *
	 * @return size in bytes, <code>-1</code> if unknown
	 */
	public long getContentSize()
	{
		return size;
	}

	/**
	 * Get the creation time.
	 *
	 * @return creation time, <code>null</code> for a new attachment
	 */
	public Instant getCreatedOn()
	{
		return createdOn;
	}

	/**
	 * Get the creator.
	 *
	 * @return creator, <code>null</code> for a new attachment
	 */
	public String getCreatedBy()
	{
		return createdBy;
	}

	/**
	 * Get the content. On read, the content is downloaded only when {@link AttachmentContent#openStream()}
	 * is called.
	 *
	 * @return content
	 */
	public AttachmentContent getContent()
	{
		return content;
	}

	/**
	 * Check if the attachment was removed by the caller and will be deleted on the next update.
	 *
	 * @return <code>true</code> if removed
	 */
	public boolean isRemoved()
	{
		return removed;
	}

	/**
	 * Mark the attachment as removed.
	 */
	void markRemoved()
	{
		this.removed = true;
		setValue(getFileName());
	}
}
