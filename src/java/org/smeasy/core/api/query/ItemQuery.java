package org.smeasy.core.api.query;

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

import org.smeasy.core.api.model.Attribute;
import org.smeasy.core.api.model.CoreItem;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Query over one item type, like a SQL <code>SELECT</code>: selected attributes, criteria, sorting and paging
 * (offset and limit). The setters return the query itself, so calls can be chained:
 * <pre>
 * ItemQuery query = ItemQuery.of("incident").where(Criteria.eq("active", true)).orderByDesc("priority").limit(50);
 * </pre>
 * The criteria are either portable ({@link Criteria}) or a native query of the platform ({@link #nativeQuery}),
 * not both. Adapters always add a final sort on the identifier, as tie-breaker for stable paging.
 */
public final class ItemQuery
{
	/** Default number of items of one page. */
	public static final int DEFAULT_LIMIT = 100;

	/**
	 * Sort criterion.
	 *
	 * @param attribute  attribute name or reserved name of a system field (see {@link SysAttr})
	 * @param descending <code>true</code> for descending order
	 */
	public record Sort(String attribute, boolean descending)
	{
		/**
		 * Validates the components.
		 *
		 * @param attribute  attribute name
		 * @param descending <code>true</code> for descending order
		 */
		public Sort
		{
			Objects.requireNonNull(attribute, "attribute");
		}

		/**
		 * Ascending sort on an attribute.
		 *
		 * @param attribute attribute name
		 * @return sort criterion
		 */
		public static Sort asc(String attribute)
		{
			return new Sort(attribute, false);
		}

		/**
		 * Descending sort on an attribute.
		 *
		 * @param attribute attribute name
		 * @return sort criterion
		 */
		public static Sort desc(String attribute)
		{
			return new Sort(attribute, true);
		}
	}

	private final String name;
	private Criteria criteria;
	private String nativeQuery;
	private final List<Sort> sorts = new ArrayList<>();
	private int offset;
	private int limit = DEFAULT_LIMIT;
	private boolean withTotal;
	private List<String> attributes;
	private boolean withDisplayValues;
	private boolean withAttachments;
	private boolean withKeys;

	private ItemQuery(String name)
	{
		this.name = Objects.requireNonNull(name, "name");
	}

	/**
	 * Create a query selecting all items of a type (all attributes, first page, default limit).
	 *
	 * @param name item type name
	 * @return new query
	 */
	public static ItemQuery of(String name)
	{
		return new ItemQuery(name);
	}

	/**
	 * Create a query by example: every modified attribute of the example becomes an equality criterion; an
	 * attribute explicitly set to <code>null</code> means <i>is empty</i>. Other operators need explicit {@link Criteria}.
	 *
	 * @param example example item
	 * @return new query
	 * @throws IllegalStateException if the example has an identifier (use a read) or no modified attribute
	 */
	public static ItemQuery from(CoreItem example)
	{
		Objects.requireNonNull(example, "example");
		if (example.getId() != null) throw new IllegalStateException("Example item '" + example.getName() + "' has an id; read it instead of searching");

		List<Criteria> criteria = new ArrayList<>();
		for (Attribute attribute : example.getModifiedAttributes())
		{
			criteria.add(Criteria.eq(attribute.getName(), attribute.getValue()));
		}
		if (criteria.isEmpty()) throw new IllegalStateException("Example item '" + example.getName() + "' has no modified attribute to search by");

		return of(example.getName()).where(Criteria.and(criteria.toArray(new Criteria[0])));
	}

	/**
	 * Create a query with a native query of the platform (not portable), e.g. a ServiceNow encoded query.
	 *
	 * @param name        item type name
	 * @param nativeQuery query in the native language of the platform
	 * @return new query
	 */
	public static ItemQuery nativeQuery(String name, String nativeQuery)
	{
		ItemQuery query = new ItemQuery(name);
		query.nativeQuery = Objects.requireNonNull(nativeQuery, "nativeQuery");

		return query;
	}

	/**
	 * Set the criteria of the query.
	 *
	 * @param criteria criteria, <code>null</code> to select all items
	 * @return this query
	 * @throws IllegalStateException for a native query
	 */
	public ItemQuery where(Criteria criteria)
	{
		if (nativeQuery != null) throw new IllegalStateException("Criteria cannot be added to a native query");
		this.criteria = criteria;

		return this;
	}

	/**
	 * Add a criterion, combined with the existing ones by logical <i>and</i>.
	 *
	 * @param criteria additional criterion
	 * @return this query
	 * @throws IllegalStateException for a native query
	 */
	public ItemQuery and(Criteria criteria)
	{
		Objects.requireNonNull(criteria, "criteria");
		if (this.criteria == null) return where(criteria);

		List<Criteria> all = new ArrayList<>();
		if (this.criteria.getOperator() == Criteria.Operator.AND) all.addAll(this.criteria.getChildren());
			else all.add(this.criteria);
		all.add(criteria);

		return where(Criteria.and(all.toArray(new Criteria[0])));
	}

	/**
	 * Add a sort criterion.
	 *
	 * @param sort sort criterion
	 * @return this query
	 */
	public ItemQuery orderBy(Sort sort)
	{
		sorts.add(Objects.requireNonNull(sort, "sort"));
		return this;
	}

	/**
	 * Add an ascending sort on an attribute.
	 *
	 * @param attribute attribute name or reserved name of a system field (e.g. <code>SysAttr.CREATED_ON.attribute()</code>)
	 * @return this query
	 */
	public ItemQuery orderBy(String attribute)
	{
		return orderBy(Sort.asc(attribute));
	}

	/**
	 * Add a descending sort on an attribute.
	 *
	 * @param attribute attribute name or reserved name of a system field
	 * @return this query
	 */
	public ItemQuery orderByDesc(String attribute)
	{
		return orderBy(Sort.desc(attribute));
	}

	/**
	 * Select the attributes to return; system fields are always returned. Without a call all attributes are
	 * returned; a call without names returns only the system fields.
	 *
	 * @param attributes attribute names
	 * @return this query
	 */
	public ItemQuery select(String... attributes)
	{
		this.attributes = Collections.unmodifiableList(new ArrayList<>(Arrays.asList(attributes)));
		return this;
	}

	/**
	 * Return the display values as well (labels of choices, display names of references).
	 *
	 * @return this query
	 */
	public ItemQuery withDisplayValues()
	{
		this.withDisplayValues = true;
		return this;
	}

	/**
	 * Return the attachments of the items as well (metadata; contents are loaded lazily).
	 *
	 * @return this query
	 */
	public ItemQuery withAttachments()
	{
		this.withAttachments = true;
		return this;
	}

	/**
	 * Ask for the keys of the items ({@link CoreItem#getDisplayKey()}, {@link CoreItem#getLinkedKeys()}): their
	 * attributes are read even when not selected.
	 *
	 * @return this query
	 */
	public ItemQuery withKeys()
	{
		this.withKeys = true;
		return this;
	}

	/**
	 * Set the index of the first item returned.
	 *
	 * @param offset offset, starting at <code>0</code>
	 * @return this query
	 */
	public ItemQuery offset(int offset)
	{
		if (offset < 0) throw new IllegalArgumentException("Offset must not be negative: " + offset);
		this.offset = offset;

		return this;
	}

	/**
	 * Set the maximum number of items returned (page size); the connector has a configured maximum.
	 *
	 * @param limit maximum number of items
	 * @return this query
	 */
	public ItemQuery limit(int limit)
	{
		if (limit < 1) throw new IllegalArgumentException("Limit must be positive: " + limit);
		this.limit = limit;

		return this;
	}

	/**
	 * Request the total number of matching items as well (may be costly).
	 *
	 * @return this query
	 */
	public ItemQuery withTotal()
	{
		this.withTotal = true;
		return this;
	}

	/**
	 * Get a copy of this query, to be changed without affecting this one.
	 *
	 * @return new query
	 */
	public ItemQuery copy()
	{
		ItemQuery copy = new ItemQuery(name);
		copy.criteria = criteria;
		copy.nativeQuery = nativeQuery;
		copy.sorts.addAll(sorts);
		copy.offset = offset;
		copy.limit = limit;
		copy.withTotal = withTotal;
		copy.attributes = attributes;
		copy.withDisplayValues = withDisplayValues;
		copy.withAttachments = withAttachments;
		copy.withKeys = withKeys;

		return copy;
	}

	/**
	 * Get the query of the following page: a copy of this query with the offset moved by the limit.
	 *
	 * @return new query
	 */
	public ItemQuery next()
	{
		return copy().offset(offset + limit);
	}

	/**
	 * Get the item type name.
	 *
	 * @return item type name
	 */
	public String getName()
	{
		return name;
	}

	/**
	 * Get the portable criteria.
	 *
	 * @return criteria, <code>null</code> when all items are selected or for a native query
	 */
	public Criteria getCriteria()
	{
		return criteria;
	}

	/**
	 * Get the native query.
	 *
	 * @return native query, <code>null</code> for a portable query
	 */
	public String getNativeQuery()
	{
		return nativeQuery;
	}

	/**
	 * Get the sort criteria, in order of priority.
	 *
	 * @return sort criteria
	 */
	public List<Sort> getSorts()
	{
		return Collections.unmodifiableList(sorts);
	}

	/**
	 * Get the index of the first item returned.
	 *
	 * @return offset
	 */
	public int getOffset()
	{
		return offset;
	}

	/**
	 * Get the maximum number of items returned.
	 *
	 * @return limit
	 */
	public int getLimit()
	{
		return limit;
	}

	/**
	 * Check if the total number of matching items is requested.
	 *
	 * @return <code>true</code> if the total is requested
	 */
	public boolean isWithTotal()
	{
		return withTotal;
	}

	/**
	 * Get the selected attributes.
	 *
	 * @return attribute names, <code>null</code> for all attributes
	 */
	public List<String> getAttributes()
	{
		return attributes;
	}

	/**
	 * Check if display values are requested.
	 *
	 * @return <code>true</code> if display values are returned
	 */
	public boolean isWithDisplayValues()
	{
		return withDisplayValues;
	}

	/**
	 * Check if attachments are requested.
	 *
	 * @return <code>true</code> if attachments are returned
	 */
	public boolean isWithAttachments()
	{
		return withAttachments;
	}

	/**
	 * Tell whether the keys of the items are asked for.
	 *
	 * @return <code>true</code> if asked for
	 */
	public boolean isWithKeys()
	{
		return withKeys;
	}

	/**
	 * Get a textual representation of the query.
	 *
	 * @return query description
	 */
	@Override
	public String toString()
	{
		return "ItemQuery[" + name + (nativeQuery != null ? ", native=" + nativeQuery : ", criteria=" + criteria)
				+ ", sorts=" + sorts + ", offset=" + offset + ", limit=" + limit + (withTotal ? ", withTotal" : "") + "]";
	}
}
