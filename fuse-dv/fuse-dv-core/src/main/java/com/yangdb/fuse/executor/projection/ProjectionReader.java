package com.yangdb.fuse.executor.projection;

/*-
 * #%L
 * fuse-dv-core
 * %%
 * Copyright (C) 2016 - 2026 The YangDb Graph Database Project
 * %%
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * #L%
 */

import com.google.inject.Inject;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.Property;
import com.yangdb.fuse.model.results.Relationship;
import com.yangdb.fuse.model.transport.ProjectionPage;
import org.opensearch.action.search.SearchResponse;
import org.opensearch.index.IndexNotFoundException;
import org.opensearch.index.query.BoolQueryBuilder;
import org.opensearch.index.query.QueryBuilders;
import org.opensearch.search.SearchHit;
import org.opensearch.search.sort.SortBuilders;
import org.opensearch.search.sort.SortOrder;
import org.opensearch.transport.client.Client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.yangdb.fuse.model.GlobalConstants.EdgeSchema.DEST_ID;
import static com.yangdb.fuse.model.GlobalConstants.EdgeSchema.DEST_TYPE;
import static com.yangdb.fuse.model.GlobalConstants.ProjectionConfigs.CURSOR_ID;
import static com.yangdb.fuse.model.GlobalConstants.ProjectionConfigs.EXECUTION_TIME;
import static com.yangdb.fuse.model.GlobalConstants.ProjectionConfigs.QUERY_ID;
import static com.yangdb.fuse.model.GlobalConstants.ProjectionConfigs.ROW_ID;
import static com.yangdb.fuse.model.GlobalConstants.ProjectionConfigs.TAG;

/**
 * Reads a query's saved results back from the projection index (ROADMAP F22.1): its ontology's
 * ({@code projection_<ontology>}, F22.3), or the shared {@code projection} index of 0.12 and before.
 * <p>
 * The projection cursor ({@code cursorType=projection}) writes one document per result row: the row's entities nested
 * by type, each relationship nested under its source entity, and a {@code rowId} numbering the rows of the query
 * 0, 1, 2, ... in result order. Pages are read with {@code search_after} on {@code rowId}, so paging needs no
 * server-side state and costs the same at any depth; {@code page} jumps straight to a page with a range filter.
 */
public class ProjectionReader {
    public static final int DEFAULT_PAGE_SIZE = 100;
    public static final int MAX_PAGE_SIZE = 10000;

    private static final String ID = "id";
    private static final String TYPE = "type";

    @Inject
    public ProjectionReader(Client client) {
        this.client = client;
    }

    /**
     * @param queryId  the query whose saved results to read
     * @param pageSize rows per page (1..{@value #MAX_PAGE_SIZE})
     * @param after    return the rows after this rowId (exclusive); null for the first page
     * @param page     1-based page number, used when {@code after} is null: page n starts at rowId (n-1)*pageSize
     * @return the page, or a page with total 0 when nothing was saved for the query
     * @throws IllegalArgumentException for a page size or page number out of range
     * @throws IllegalStateException    when the query's rows were saved without row numbers (before F22.1)
     */
    public ProjectionPage read(String queryId, int pageSize, Long after, Integer page) {
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("pageSize must be between 1 and " + MAX_PAGE_SIZE + ", was " + pageSize);
        }
        if (after == null && page != null) {
            if (page < 1) {
                throw new IllegalArgumentException("page is 1-based, was " + page);
            }
            after = page == 1 ? null : (long) (page - 1) * pageSize - 1;
        }

        long total = count(QueryBuilders.termQuery(QUERY_ID, queryId));
        if (total == 0) {
            return new ProjectionPage(queryId, 0, pageSize, after, null, emptyResults(queryId));
        }
        BoolQueryBuilder numbered = QueryBuilders.boolQuery()
                .filter(QueryBuilders.termQuery(QUERY_ID, queryId))
                .filter(QueryBuilders.existsQuery(ROW_ID));
        if (count(numbered) == 0) {
            throw new IllegalStateException("The saved results of query " + queryId + " have no row numbers: they were "
                    + "written by a version before row numbering. Run the query again with cursorType=projection.");
        }

        // one row more than the page, to know whether another page follows
        org.opensearch.action.search.SearchRequestBuilder search = client.prepareSearch(ProjectionIndex.ALL).setIndicesOptions(ProjectionIndex.READ_OPTIONS)
                .setQuery(numbered)
                .addSort(SortBuilders.fieldSort(ROW_ID).order(SortOrder.ASC).unmappedType("long"))
                .setSize(pageSize + 1);
        if (after != null) {
            search.searchAfter(new Object[]{after});
        }
        SearchHit[] hits = search.get().getHits().getHits();

        int rows = Math.min(hits.length, pageSize);
        AssignmentsQueryResult.Builder<Entity, Relationship> results = AssignmentsQueryResult.Builder.instance();
        results.withQueryId(queryId);
        String cursorId = null;
        long timestamp = 0;
        for (int i = 0; i < rows; i++) {
            Map<String, Object> source = hits[i].getSourceAsMap();
            if (cursorId == null) {
                cursorId = string(source.get(CURSOR_ID));
                timestamp = source.get(EXECUTION_TIME) instanceof Number ? ((Number) source.get(EXECUTION_TIME)).longValue() : 0;
            }
            results.withAssignment(toAssignment(source));
        }
        if (cursorId != null) {
            results.withCursorId(cursorId).withTimestamp(timestamp);
        }
        Long next = hits.length > pageSize ? rowId(hits[pageSize - 1]) : null;
        return new ProjectionPage(queryId, total, pageSize, after, next, results.build());
    }

    /**
     * The rowId the next row saved for this query should get: one past the highest saved so far, or 0. A query can
     * be projected by more than one cursor; continuing the numbering keeps rowIds unique within the query.
     */
    public static long nextRowId(Client client, String queryId) {
        try {
            SearchResponse response = client.prepareSearch(ProjectionIndex.ALL).setIndicesOptions(ProjectionIndex.READ_OPTIONS)
                    .setQuery(QueryBuilders.termQuery(QUERY_ID, queryId))
                    .addSort(SortBuilders.fieldSort(ROW_ID).order(SortOrder.DESC).unmappedType("long"))
                    .setFetchSource(false)
                    .setSize(1)
                    .get();
            SearchHit[] hits = response.getHits().getHits();
            if (hits.length == 0 || hits[0].getSortValues().length == 0 || !(hits[0].getSortValues()[0] instanceof Number)) {
                return 0;
            }
            long max = ((Number) hits[0].getSortValues()[0]).longValue();
            // a missing rowId sorts as Long.MIN_VALUE in descending order
            return max < 0 ? 0 : max + 1;
        } catch (IndexNotFoundException e) {
            return 0;
        }
    }

    /** F35.3b: another cursor than {@code cursorId} has saved rows of the query, numbered {@code firstRow} or higher */
    public static boolean othersSavedFrom(Client client, String queryId, String cursorId, long firstRow) {
        return client.prepareSearch(ProjectionIndex.ALL).setIndicesOptions(ProjectionIndex.READ_OPTIONS)
                .setQuery(QueryBuilders.boolQuery()
                        .filter(QueryBuilders.termQuery(QUERY_ID, queryId))
                        .filter(QueryBuilders.rangeQuery(ROW_ID).gte(firstRow))
                        .mustNot(QueryBuilders.termQuery(CURSOR_ID, cursorId)))
                .setFetchSource(false)
                .setSize(1)
                .get().getHits().getHits().length > 0;
    }

    // ------------------------------------------------------------------ document -> assignment

    /**
     * One saved row as an assignment. Root-level arrays are the row's entities, by type; an entity's nested arrays
     * whose elements carry {@code entityB.id} are its outgoing relationships.
     */
    @SuppressWarnings("unchecked")
    static Assignment<Entity, Relationship> toAssignment(Map<String, Object> source) {
        List<Map<String, Object>> entities = new ArrayList<>();
        for (Map.Entry<String, Object> field : source.entrySet()) {
            if (field.getValue() instanceof List) {
                for (Object element : (List<Object>) field.getValue()) {
                    if (element instanceof Map && ((Map<String, Object>) element).containsKey(ID)) {
                        entities.add((Map<String, Object>) element);
                    }
                }
            }
        }
        // by type and id: entities of different types may share an id (Q109)
        Map<List<String>, String> tags = new HashMap<>();
        entities.forEach(e -> tags.putIfAbsent(Arrays.asList(string(e.get(TYPE)), string(e.get(ID))), string(e.get(TAG))));

        Assignment.Builder<Entity, Relationship> assignment = Assignment.Builder.instance();
        for (Map<String, Object> e : entities) {
            List<Property> properties = new ArrayList<>();
            for (Map.Entry<String, Object> field : e.entrySet()) {
                String key = field.getKey();
                if (isRelationshipArray(field.getValue())) {
                    for (Object r : (List<Object>) field.getValue()) {
                        assignment.withRelationship(toRelationship(e, (Map<String, Object>) r, tags));
                    }
                } else if (!ID.equals(key) && !TYPE.equals(key) && !TAG.equals(key)) {
                    properties.add(new Property(key, field.getValue()));
                }
            }
            Entity.Builder entity = Entity.Builder.instance()
                    .withEID(string(e.get(ID)))
                    .withEType(string(e.get(TYPE)))
                    .withProperties(properties);
            if (e.get(TAG) != null) {
                entity.withETag(Collections.singleton(string(e.get(TAG))));
            }
            assignment.withEntity(entity.build());
        }
        return assignment.build();
    }

    @SuppressWarnings("unchecked")
    private static boolean isRelationshipArray(Object value) {
        if (!(value instanceof List) || ((List<Object>) value).isEmpty()) {
            return false;
        }
        Object first = ((List<Object>) value).get(0);
        return first instanceof Map && ((Map<String, Object>) first).containsKey(DEST_ID);
    }

    private static Relationship toRelationship(Map<String, Object> source, Map<String, Object> r, Map<List<String>, String> tags) {
        String target = string(r.get(DEST_ID));
        List<Property> properties = new ArrayList<>();
        for (Map.Entry<String, Object> field : r.entrySet()) {
            String key = field.getKey();
            if (!ID.equals(key) && !TYPE.equals(key) && !TAG.equals(key) && !DEST_ID.equals(key) && !DEST_TYPE.equals(key)) {
                properties.add(new Property(key, field.getValue()));
            }
        }
        return Relationship.Builder.instance()
                .withRID(string(r.get(ID)))
                .withRType(string(r.get(TYPE)))
                .withRTag(string(r.get(TAG)))
                .withEID1(string(source.get(ID)))
                .withETag1(string(source.get(TAG)))
                .withEID2(target)
                .withETag2(tags.get(Arrays.asList(string(r.get(DEST_TYPE)), target)))
                .withDirectional(true)
                .withProperties(properties)
                .build();
    }

    // ------------------------------------------------------------------ helpers

    private long count(org.opensearch.index.query.QueryBuilder query) {
        try {
            return client.prepareSearch(ProjectionIndex.ALL).setIndicesOptions(ProjectionIndex.READ_OPTIONS).setQuery(query).setSize(0).setTrackTotalHits(true)
                    .get().getHits().getTotalHits().value();
        } catch (IndexNotFoundException e) {
            return 0;
        }
    }

    private static Long rowId(SearchHit hit) {
        Object[] sort = hit.getSortValues();
        return sort.length > 0 && sort[0] instanceof Number ? ((Number) sort[0]).longValue() : null;
    }

    private static AssignmentsQueryResult<Entity, Relationship> emptyResults(String queryId) {
        AssignmentsQueryResult.Builder<Entity, Relationship> builder = AssignmentsQueryResult.Builder.instance();
        return builder.withQueryId(queryId).withAssignments(new ArrayList<>()).build();
    }

    private static String string(Object value) {
        return value == null ? null : value.toString();
    }

    private final Client client;
}
