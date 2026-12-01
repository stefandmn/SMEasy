package org.smeasy.remedy.internal;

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

import com.bmc.arsys.api.ARException;
import com.bmc.arsys.api.ARServerUser;
import com.bmc.arsys.api.Constants;
import com.bmc.arsys.api.Entry;
import com.bmc.arsys.api.Field;
import com.bmc.arsys.api.OutputInteger;
import com.bmc.arsys.api.QualifierInfo;
import com.bmc.arsys.api.SortInfo;
import com.bmc.arsys.api.Value;

import java.util.List;
import java.util.Map;

/**
 * The calls of the AR Java API used by the connector, with the qualification given as text. The connector
 * talks to the server only through this interface, so that it can be tested without a server.
 */
public interface RemedySession
{
	/**
	 * Get the data fields of a form.
	 *
	 * @param form form name
	 * @return data fields
	 * @throws ARException on a server error
	 */
	List<Field> fields(String form) throws ARException;

	/**
	 * Get a page of entries.
	 *
	 * @param form          form name
	 * @param qualification AR qualification, <code>null</code> for all entries
	 * @param offset        first entry (0 based)
	 * @param limit         maximum number of entries (at least 1)
	 * @param sorts         sorts
	 * @param fieldIds      fields to return
	 * @param matches       receives the number of matching entries, <code>null</code> if not needed
	 * @return entries
	 * @throws ARException on a server error
	 */
	List<Entry> list(String form, String qualification, int offset, int limit, List<SortInfo> sorts, int[] fieldIds, OutputInteger matches) throws ARException;

	/**
	 * Get one entry.
	 *
	 * @param form     form name
	 * @param id       entry id
	 * @param fieldIds fields to return, <code>null</code> for all
	 * @return entry
	 * @throws ARException on a server error (302 if the entry does not exist)
	 */
	Entry get(String form, String id, int[] fieldIds) throws ARException;

	/**
	 * Create an entry.
	 *
	 * @param form  form name
	 * @param entry values
	 * @return id of the new entry
	 * @throws ARException on a server error
	 */
	String create(String form, Entry entry) throws ARException;

	/**
	 * Change an entry.
	 *
	 * @param form  form name
	 * @param id    entry id
	 * @param entry changed values
	 * @throws ARException on a server error
	 */
	void set(String form, String id, Entry entry) throws ARException;

	/**
	 * Delete an entry.
	 *
	 * @param form form name
	 * @param id   entry id
	 * @throws ARException on a server error
	 */
	void delete(String form, String id) throws ARException;

	/**
	 * Get the content of an attachment field.
	 *
	 * @param form    form name
	 * @param id      entry id
	 * @param fieldId attachment field id
	 * @return content
	 * @throws ARException on a server error
	 */
	byte[] blob(String form, String id, int fieldId) throws ARException;

	/**
	 * Get server information values.
	 *
	 * @param ids server information ids (<code>Constants.AR_SERVER_INFO_*</code>)
	 * @return values by id
	 * @throws ARException on a server error
	 */
	Map<Integer, Value> serverInfo(int[] ids) throws ARException;

	/**
	 * Release the session on the server.
	 */
	void close();

	/**
	 * Session over an {@link ARServerUser}. The AR server user is not meant for concurrent calls: the calls are
	 * serialized. The login happens on the first call.
	 * <p>
	 * To verify on a server: a <code>null</code> qualification lists all entries; <code>parseQualification</code>
	 * resolves field names in single quotes.
	 */
	final class Server implements RemedySession
	{
		private final ARServerUser user;
		private boolean loggedIn;

		/**
		 * Create a session.
		 *
		 * @param user AR server user, configured (server, port, credentials) but not logged in
		 */
		public Server(ARServerUser user)
		{
			this.user = user;
		}

		private void login() throws ARException
		{
			if (!loggedIn)
			{
				user.login();
				loggedIn = true;
			}
		}

		@Override
		public synchronized List<Field> fields(String form) throws ARException
		{
			login();
			return user.getListFieldObjects(form, Constants.AR_FIELD_TYPE_DATA);
		}

		@Override
		public synchronized List<Entry> list(String form, String qualification, int offset, int limit, List<SortInfo> sorts, int[] fieldIds,
											 OutputInteger matches) throws ARException
		{
			login();
			QualifierInfo qualifier = qualification != null ? user.parseQualification(form, qualification) : null;
			return user.getListEntryObjects(form, qualifier, offset, limit, sorts, fieldIds, false, matches);
		}

		@Override
		public synchronized Entry get(String form, String id, int[] fieldIds) throws ARException
		{
			login();
			return user.getEntry(form, id, fieldIds);
		}

		@Override
		public synchronized String create(String form, Entry entry) throws ARException
		{
			login();
			return user.createEntry(form, entry);
		}

		@Override
		public synchronized void set(String form, String id, Entry entry) throws ARException
		{
			login();
			user.setEntry(form, id, entry, null, Constants.AR_JOIN_SETOPTION_NONE);
		}

		@Override
		public synchronized void delete(String form, String id) throws ARException
		{
			login();
			user.deleteEntry(form, id, Constants.AR_JOIN_DELOPTION_NONE);
		}

		@Override
		public synchronized byte[] blob(String form, String id, int fieldId) throws ARException
		{
			login();
			return user.getEntryBlob(form, id, fieldId);
		}

		@Override
		public synchronized Map<Integer, Value> serverInfo(int[] ids) throws ARException
		{
			login();
			return user.getServerInfo(ids);
		}

		@Override
		public synchronized void close()
		{
			if (loggedIn)
			{
				user.logout();
				loggedIn = false;
			}
		}
	}
}
