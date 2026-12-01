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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Content of an attachment. Content is always streamed: on read it is downloaded only when
 * {@link #openStream()} is called.
 */
public interface AttachmentContent
{
	/**
	 * Open a stream over the content. The caller must close the stream.
	 *
	 * @return content stream
	 * @throws IOException if the content cannot be read, or a one-shot stream was already consumed
	 */
	InputStream openStream() throws IOException;

	/**
	 * Get the content length.
	 *
	 * @return length in bytes, <code>-1</code> if unknown
	 */
	long length();

	/**
	 * Get the content (MIME) type.
	 *
	 * @return content type, <code>null</code> if unknown
	 */
	String contentType();

	/**
	 * Check if the content can be read more than once. A one-shot content is never uploaded with retry.
	 *
	 * @return <code>true</code> if {@link #openStream()} can be called repeatedly
	 */
	boolean isRepeatable();

	/**
	 * Create a content backed by a file.
	 *
	 * @param file        file path
	 * @param contentType content type, <code>null</code> to guess it from the file name
	 * @return repeatable content
	 */
	static AttachmentContent ofFile(Path file, String contentType)
	{
		Objects.requireNonNull(file, "file");
		String type = contentType != null ? contentType : guessContentType(file.getFileName().toString());

		return new AttachmentContent()
		{
			@Override
			public InputStream openStream() throws IOException
			{
				return Files.newInputStream(file);
			}

			@Override
			public long length()
			{
				try
				{
					return Files.size(file);
				}
				catch (IOException e)
				{
					return -1;
				}
			}

			@Override
			public String contentType()
			{
				return type;
			}

			@Override
			public boolean isRepeatable()
			{
				return true;
			}
		};
	}

	/**
	 * Create a content backed by a byte array. The array is copied.
	 *
	 * @param data        content bytes
	 * @param contentType content type, <code>null</code> if unknown
	 * @return repeatable content
	 */
	static AttachmentContent ofBytes(byte[] data, String contentType)
	{
		byte[] copy = Objects.requireNonNull(data, "data").clone();

		return new AttachmentContent()
		{
			@Override
			public InputStream openStream()
			{
				return new ByteArrayInputStream(copy);
			}

			@Override
			public long length()
			{
				return copy.length;
			}

			@Override
			public String contentType()
			{
				return contentType;
			}

			@Override
			public boolean isRepeatable()
			{
				return true;
			}
		};
	}

	/**
	 * Create a one-shot content backed by an input stream. The stream can be opened only once.
	 *
	 * @param in          content stream
	 * @param length      content length, <code>-1</code> if unknown
	 * @param contentType content type, <code>null</code> if unknown
	 * @return one-shot content
	 */
	static AttachmentContent ofStream(InputStream in, long length, String contentType)
	{
		Objects.requireNonNull(in, "in");
		AtomicBoolean consumed = new AtomicBoolean();

		return new AttachmentContent()
		{
			@Override
			public InputStream openStream() throws IOException
			{
				if (consumed.getAndSet(true)) throw new IOException("Attachment stream was already consumed");
				return in;
			}

			@Override
			public long length()
			{
				return length;
			}

			@Override
			public String contentType()
			{
				return contentType;
			}

			@Override
			public boolean isRepeatable()
			{
				return false;
			}
		};
	}

	/**
	 * Guess the content type of a file from its name.
	 *
	 * @param fileName file name
	 * @return guessed content type, <code>application/octet-stream</code> if unknown
	 */
	static String guessContentType(String fileName)
	{
		String type = fileName != null ? java.net.URLConnection.guessContentTypeFromName(fileName) : null;
		return type != null ? type : "application/octet-stream";
	}
}
