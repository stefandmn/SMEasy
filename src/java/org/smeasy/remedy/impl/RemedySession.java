package org.smeasy.remedy.impl;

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
import com.bmc.arsys.api.ARException;
import com.bmc.arsys.api.ARServerUser;
import com.bmc.arsys.api.Constants;
import com.bmc.arsys.api.Container;
import com.bmc.arsys.api.Entry;
import com.bmc.arsys.api.Field;
import com.bmc.arsys.api.OutputInteger;
import com.bmc.arsys.api.QualifierInfo;
import com.bmc.arsys.api.Reference;
import com.bmc.arsys.api.ReferenceType;
import com.bmc.arsys.api.SortInfo;
import com.bmc.arsys.api.StructItemInfo;
import com.bmc.arsys.api.Value;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The calls of the AR Java API used by the connector, with the qualification given as text. The connector
 * talks to the server only through this interface, so that it can be tested without a server.
 */
public interface RemedySession
{
	/**
	 * Get the export items of a packing list: its references that are definitions, without duplicates, then the
	 * packing list itself.
	 *
	 * @param container packing list
	 * @return export items
	 */
	static List<StructItemInfo> items(Container container)
	{
		Map<String, StructItemInfo> items = new LinkedHashMap<>();
		if (container.getReferences() != null)
		{
			for (Reference reference : container.getReferences())
			{
				int type = type(reference.getReferenceType());
				if (type >= 0 && reference.getName() != null && !reference.getName().isEmpty())
				{
					items.putIfAbsent(type + ":" + reference.getName(), new StructItemInfo(type, reference.getName()));
				}
			}
		}
		items.put(StructItemInfo.CONTAINER + ":" + container.getName(), new StructItemInfo(StructItemInfo.CONTAINER, container.getName()));
		return new ArrayList<>(items.values());
	}

	/**
	 * Get the export type of a reference of a container, -1 for a reference that is not a definition (data, help
	 * files, ...).
	 *
	 * @param type reference type
	 * @return export type ({@link StructItemInfo} constant) or -1
	 */
	static int type(ReferenceType type)
	{
		if (type == null) return -1;
		if (type.equals(ReferenceType.SCHEMA)) return StructItemInfo.SCHEMA;
		if (type.equals(ReferenceType.FILTER)) return StructItemInfo.FILTER;
		if (type.equals(ReferenceType.ESCALATION)) return StructItemInfo.ESCALATION;
		if (type.equals(ReferenceType.ACTIVELINK)) return StructItemInfo.ACTIVE_LINK;
		if (type.equals(ReferenceType.CHAR_MENU)) return StructItemInfo.CHAR_MENU;
		if (type.equals(ReferenceType.IMAGE)) return StructItemInfo.IMAGE;
		if (type.equals(ReferenceType.ASSOCIATION)) return StructItemInfo.ASSOCIATION;
		if (type.equals(ReferenceType.PACKINGLIST_DSOPOOL)) return StructItemInfo.DIST_POOL;
		if (type.equals(ReferenceType.CONTAINER) || type.equals(ReferenceType.PACKINGLIST_GUIDE) || type.equals(ReferenceType.PACKINGLIST_APP)
				|| type.equals(ReferenceType.PACKINGLIST_PACK) || type.equals(ReferenceType.PACKINGLIST_FILTER_GUIDE))
		{
			return StructItemInfo.CONTAINER;
		}
		return -1;
	}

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
	 * Merge an entry in one call, the server deciding between update and create (<code>mergeEntry</code> with a
	 * qualification, as in AREasy): the entry matching the qualification is changed following the merge type (e.g.
	 * <code>AR_MERGE_ENTRY_DUP_MERGE</code>: the values given are written, the others kept), else a new entry is
	 * created. Several matches: following the multi-match option (<code>AR_MERGE_MULTIOPTIONS_*</code>). To verify on
	 * a server: the id returned for an update (AREasy also handles an empty one) and the answer for several matches.
	 *
	 * @param form          form name
	 * @param entry         values
	 * @param qualification qualification on the merge keys, <code>null</code> for the classic merge on the Request ID
	 *                      (field 1 of the entry)
	 * @param mergeType     merge type and options (<code>Constants.AR_MERGE_*</code>)
	 * @param multimatch    several matches: <code>Constants.AR_MERGE_MULTIOPTIONS_*</code>
	 * @return id of the entry updated or created, may be empty
	 * @throws ARException on a server error
	 */
	String merge(String form, Entry entry, String qualification, int mergeType, int multimatch) throws ARException;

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
	 * Get the names of the packing lists of the server.
	 *
	 * @return names
	 * @throws ARException on an error of the AR server
	 */
	List<String> packingLists() throws ARException;

	/**
	 * Get the objects of a packing list, as export items: the objects it references (forms, active links, filters,
	 * escalations, menus, images, guides, applications, ...) and the packing list itself, last.
	 *
	 * @param name name of the packing list
	 * @return export items
	 * @throws ARException on an error of the AR server (e.g. no such packing list)
	 */
	List<StructItemInfo> packingList(String name) throws ARException;

	/**
	 * Export definitions in the AR XML format.
	 *
	 * @param items objects to export
	 * @return content of the XML definition file
	 * @throws ARException on an error of the AR server
	 */
	byte[] exportDef(List<StructItemInfo> items) throws ARException;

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
		private static final Logger log = LoggerFactory.getLogger(Server.class);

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
				log.debug("AR login to {}:{} as {}", user.getServer(), user.getPort(), user.getUser());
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
		public synchronized String merge(String form, Entry entry, String qualification, int mergeType, int multimatch) throws ARException
		{
			login();
			if (qualification == null) return user.mergeEntry(form, entry, mergeType);

			QualifierInfo qualifier = user.parseQualification(form, qualification);
			return user.mergeEntry(form, entry, mergeType, qualifier, multimatch);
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
		public synchronized List<String> packingLists() throws ARException
		{
			login();
			return user.getListContainer(0, new int[]{Constants.ARCON_PACK}, true, null, null);
		}

		@Override
		public synchronized List<StructItemInfo> packingList(String name) throws ARException
		{
			login();
			List<StructItemInfo> items = items(user.getContainer(name));
			log.debug("Packing list '{}': {} object(s) to export", name, items.size() - 1);
			return items;
		}

		@Override
		public synchronized byte[] exportDef(List<StructItemInfo> items) throws ARException
		{
			login();
			Path file = null;
			try
			{
				file = Files.createTempFile("smeasy-export-", ".xml");
				user.exportDefToFile(items, true, file.toString(), true);
				return Files.readAllBytes(file);
			}
			catch (IOException e)
			{
				throw new UncheckedIOException("Cannot write the definitions: " + e.getMessage(), e);
			}
			finally
			{
				if (file != null)
				{
					try
					{
						Files.deleteIfExists(file);
					}
					catch (IOException e)
					{
						// a temporary file
					}
				}
			}
		}

		@Override
		public synchronized void close()
		{
			if (loggedIn)
			{
				log.debug("AR logout from {}", user.getServer());
				user.logout();
				loggedIn = false;
			}
		}
	}

	/**
	 * Sessions used by concurrent calls (<code>sessions</code> of the connector): every call takes a free session,
	 * created (and logged in) when needed up to the maximum, else waits for one.
	 */
	final class Pool implements RemedySession
	{
		private static final Logger log = LoggerFactory.getLogger(Pool.class);

		private final java.util.function.Supplier<RemedySession> factory;
		private final int max;
		private final java.util.Deque<RemedySession> free = new java.util.ArrayDeque<>();
		private final List<RemedySession> all = new ArrayList<>();
		private boolean closed;

		/**
		 * Create a pool.
		 *
		 * @param factory creates a session
		 * @param max     sessions at most
		 */
		public Pool(java.util.function.Supplier<RemedySession> factory, int max)
		{
			this.factory = factory;
			this.max = Math.max(1, max);
		}

		/** A call on one session */
		private interface Call<T>
		{
			T on(RemedySession session) throws ARException;
		}

		private <T> T call(Call<T> call) throws ARException
		{
			RemedySession session = take();
			try
			{
				return call.on(session);
			}
			finally
			{
				release(session);
			}
		}

		private synchronized RemedySession take()
		{
			while (true)
			{
				if (closed) throw new IllegalStateException("Connector closed");
				if (!free.isEmpty()) return free.pop();
				if (all.size() < max)
				{
					RemedySession session = factory.get();
					all.add(session);
					log.debug("AR session {} of {}", all.size(), max);
					return session;
				}
				try
				{
					wait();
				}
				catch (InterruptedException e)
				{
					Thread.currentThread().interrupt();
					throw new IllegalStateException("Interrupted while waiting for an AR session", e);
				}
			}
		}

		private synchronized void release(RemedySession session)
		{
			free.push(session);
			notifyAll();
		}

		/**
		 * Get the sessions created so far (tests).
		 *
		 * @return number of sessions
		 */
		public synchronized int size()
		{
			return all.size();
		}

		@Override
		public List<Field> fields(String form) throws ARException
		{
			return call(s -> s.fields(form));
		}

		@Override
		public List<Entry> list(String form, String qualification, int offset, int limit, List<SortInfo> sorts, int[] fieldIds, OutputInteger matches) throws ARException
		{
			return call(s -> s.list(form, qualification, offset, limit, sorts, fieldIds, matches));
		}

		@Override
		public Entry get(String form, String id, int[] fieldIds) throws ARException
		{
			return call(s -> s.get(form, id, fieldIds));
		}

		@Override
		public String create(String form, Entry entry) throws ARException
		{
			return call(s -> s.create(form, entry));
		}

		@Override
		public String merge(String form, Entry entry, String qualification, int mergeType, int multimatch) throws ARException
		{
			return call(s -> s.merge(form, entry, qualification, mergeType, multimatch));
		}

		@Override
		public void set(String form, String id, Entry entry) throws ARException
		{
			call(s ->
			{
				s.set(form, id, entry);
				return null;
			});
		}

		@Override
		public void delete(String form, String id) throws ARException
		{
			call(s ->
			{
				s.delete(form, id);
				return null;
			});
		}

		@Override
		public byte[] blob(String form, String id, int fieldId) throws ARException
		{
			return call(s -> s.blob(form, id, fieldId));
		}

		@Override
		public Map<Integer, Value> serverInfo(int[] ids) throws ARException
		{
			return call(s -> s.serverInfo(ids));
		}

		@Override
		public List<String> packingLists() throws ARException
		{
			return call(s -> s.packingLists());
		}

		@Override
		public List<StructItemInfo> packingList(String name) throws ARException
		{
			return call(s -> s.packingList(name));
		}

		@Override
		public byte[] exportDef(List<StructItemInfo> items) throws ARException
		{
			return call(s -> s.exportDef(items));
		}

		@Override
		public void close()
		{
			List<RemedySession> sessions;
			synchronized (this)
			{
				closed = true;
				sessions = new ArrayList<>(all);
				all.clear();
				free.clear();
				notifyAll();
			}
			for (RemedySession session : sessions) session.close();
		}
	}
}
