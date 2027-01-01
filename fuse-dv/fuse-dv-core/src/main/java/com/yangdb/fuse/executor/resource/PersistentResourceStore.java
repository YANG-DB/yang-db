package com.yangdb.fuse.executor.resource;

/*-
 * #%L
 * fuse-dv-core
 * %%
 * Copyright (C) 2016 - 2019 The YangDb Graph Database Project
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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.google.inject.Inject;
import com.google.inject.Provider;
import com.yangdb.fuse.dispatcher.cursor.CompositeCursorFactory;
import com.yangdb.fuse.dispatcher.cursor.CreateCursorRequestDeserializer;
import com.yangdb.fuse.dispatcher.provision.PointInTimes;
import com.yangdb.fuse.dispatcher.resource.CursorLease;
import com.yangdb.fuse.dispatcher.resource.CursorPosition;
import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.PageResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.ResourceStore;
import com.yangdb.fuse.dispatcher.resource.store.SystemResourceKind;
import com.yangdb.fuse.executor.ExecutorModule;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.execution.plan.PlanCodec;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.QueryResultBase;
import com.yangdb.fuse.model.results.Relationship;
import com.yangdb.fuse.model.transport.CreateQueryRequest;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import org.opensearch.action.admin.indices.create.CreateIndexRequest;
import org.opensearch.action.admin.indices.create.CreateIndexResponse;
import org.opensearch.action.delete.DeleteResponse;
import org.opensearch.action.get.GetResponse;
import org.opensearch.action.index.IndexResponse;
import org.opensearch.action.search.SearchRequestBuilder;
import org.opensearch.action.search.SearchResponse;
import org.opensearch.action.support.ActiveShardCount;
import org.opensearch.transport.client.Client;
import org.opensearch.index.IndexNotFoundException;
import org.opensearch.core.rest.RestStatus;

import java.io.IOException;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static com.yangdb.fuse.model.transport.CreateQueryRequestMetadata.StorageType._stored;
import static org.opensearch.common.xcontent.XContentFactory.jsonBuilder;
import static org.opensearch.index.query.QueryBuilders.boolQuery;
import static org.opensearch.index.query.QueryBuilders.matchAllQuery;
import static org.opensearch.index.query.QueryBuilders.rangeQuery;
import static org.opensearch.index.query.QueryBuilders.termQuery;

public class PersistentResourceStore implements ResourceStore {
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(PersistentResourceStore.class);

    public static final String SYSTEM = "fuse_system";
    public static final String PROJECTION = "projection";
    public static final String ID = "id";
    public static final String NAME = "name";
    public static final String TTL = "ttl";
    public static final String CREATION_TIME = "creationTime";
    public static final String QUERY = "query";
    public static final String ASG = "asg";
    public static final String REQUEST = "request";
    public static final String TYPE = "type";
    public static final String STORAGE_TYPE = "storageType";
    /**
     * the chosen plan (F35.1), since F35.3b in the compact form of {@link PlanCodec}, so a query read back gets its plan
     * and a new cursor on it works; a plan saved before (no version) is not read, and that query answers 409 as before
     */
    public static final String PLAN = "plan";
    /** the rows all pages of a cursor return together, -1 for no cap (F2.1 shortestPath: 1); read back with the plan */
    public static final String MAX_ROWS = "maxRows";
    public static final String QUERY_ID = "queryId";
    public static final String CURSOR_ID = "cursorId";
    public static final String STATE = "state";
    public static final String CURSOR_OPEN = "open";
    public static final String PAGE_ID = "pageId";
    public static final String REQUESTED_SIZE = "requestedSize";
    public static final String ACTUAL_SIZE = "actualSize";
    public static final String EXECUTION_TIME = "executionTime";
    /** a saved page's rows, as JSON (F35.2), and their class */
    public static final String DATA = "data";
    public static final String DATA_TYPE = "dataType";
    /** the position of a cursor on a Point in Time ({@link CursorPosition}, F35.3b); absent on any other cursor */
    public static final String POINT_IN_TIME = "pointInTime";
    public static final String QUERY_CREATED = "queryCreated";
    public static final String PAGES_RETURNED = "pagesReturned";
    public static final String ROWS_DIGEST = "rowsDigest";
    /** the rowId of the first row a projection's cursor saves, once it has read one */
    public static final String FIRST_ROW = "firstRow";
    static final int DELETE_BATCH = 1000;
    /**
     * setting: the largest page, in bytes of its rows' JSON, that is saved (F35.2). A larger page is still returned,
     * only not saved, so it can't be read back by another engine task. 0 or less saves no page.
     */
    public static final String pageMaxBytesName = "fuse.resources.pageMaxBytes";
    public static final int DEFAULT_PAGE_MAX_BYTES = 512 * 1024;
    private int pageMaxBytes = DEFAULT_PAGE_MAX_BYTES;
    /**
     * setting: how long after its last heartbeat a cursor is still another engine task's (F35.3a). Until then its next
     * page is refused here; after it, a cursor on a Point in Time is taken over (F35.3b). The holder renews the
     * heartbeat with every page, and while it reads one.
     */
    public static final String cursorLeaseName = "fuse.resources.cursorLeaseMillis";
    public static final long DEFAULT_CURSOR_LEASE_MILLIS = 30_000L;
    private long cursorLeaseMillis = DEFAULT_CURSOR_LEASE_MILLIS;
    /**
     * setting: minutes between two sweeps that delete the expired queries, cursors and pages (F35.4); 0 switches the
     * sweep off (the clean-up call {@code DELETE /fuse/projection?olderThan=} still deletes them)
     */
    public static final String sweepMinutesName = "fuse.resources.sweepMinutes";
    public static final int DEFAULT_SWEEP_MINUTES = 60;
    private java.util.concurrent.ScheduledExecutorService sweeper;
    /** this engine task, drawn when it starts: a cursor saved by another engine (or before a restart) has another id */
    private final String engineId = UUID.randomUUID().toString();
    private static final java.util.concurrent.ScheduledExecutorService HEARTBEATS =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> daemon(r, "fuse-cursor-heartbeat"));
    /**
     * the former mapping type of the stored queries; OpenSearch 2.x has no types, the documents carry
     * {@link SystemResourceKind#FIELD} = {@link SystemResourceKind#QUERY} instead
     */
    public static final String RESOURCE = "resource";
    private Client client;
    private ObjectMapper mapper;
    private PlanCodec planCodec;

    /**
     * @param client not a request's client: that one refuses searches once it is older than the cursor timeout of the
     *               request it was made for, and this store lives as long as the engine (Q88)
     */
    @Inject
    public PersistentResourceStore(@com.google.inject.name.Named(ExecutorModule.globalClient) Provider<Client> client, ObjectMapper mapper,
                                   Set<CompositeCursorFactory.Binding> cursorBindings) {
        this.client = client.get();
        this.mapper = mapper;
        SimpleModule module = new SimpleModule();
        module.addDeserializer(CreateCursorRequest.class, new CreateCursorRequestDeserializer(cursorBindings));
        mapper.registerModules(module);
        this.planCodec = new PlanCodec(mapper);
    }

    @Inject(optional = true)
    public void setPageMaxBytes(@com.google.inject.name.Named(pageMaxBytesName) Integer pageMaxBytes) {
        this.pageMaxBytes = pageMaxBytes == null ? DEFAULT_PAGE_MAX_BYTES : pageMaxBytes;
    }

    @Inject(optional = true)
    public void setCursorLeaseMillis(@com.google.inject.name.Named(cursorLeaseName) Long cursorLeaseMillis) {
        this.cursorLeaseMillis = cursorLeaseMillis == null ? DEFAULT_CURSOR_LEASE_MILLIS : cursorLeaseMillis;
    }

    /**
     * starts the periodic sweep of F35.4, one per engine task; every task runs its own, which is safe because a delete
     * of a document another task already deleted is not an error. The first sweep comes after a random part of the
     * interval, so tasks started together don't all sweep at once. 0 or less: no sweep.
     */
    @Inject(optional = true)
    public void setSweepMinutes(@com.google.inject.name.Named(sweepMinutesName) Integer sweepMinutes) {
        startSweep(sweepMinutes == null ? DEFAULT_SWEEP_MINUTES : sweepMinutes);
    }

    synchronized void startSweep(int minutes) {
        stopSweep();
        if (minutes <= 0) return;
        final long interval = minutes * 60_000L;
        sweeper = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> daemon(r, "fuse-resource-sweep"));
        sweeper.scheduleWithFixedDelay(this::sweepQuietly,
                (long) (Math.random() * interval), interval, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    private static Thread daemon(Runnable work, String name) {
        final Thread thread = new Thread(work, name);
        thread.setDaemon(true);
        return thread;
    }

    synchronized void stopSweep() {
        if (sweeper != null) sweeper.shutdownNow();
        sweeper = null;
    }

    boolean isSweeping() {
        return sweeper != null;
    }

    /** a failed sweep is logged and the next one tries again */
    void sweepQuietly() {
        try {
            final long deleted = deleteExpiredPages(System.currentTimeMillis());
            if (deleted > 0) LOGGER.info("expiry sweep deleted {} documents from {}", deleted, SYSTEM);
        } catch (RuntimeException e) {
            LOGGER.warn("expiry sweep failed: {}", e.toString());
        }
    }

    /** the id of this engine task, as written on the cursors it holds */
    public String getEngineId() {
        return engineId;
    }

    /**
     * a page's rows as JSON, or empty when they are over {@link #pageMaxBytes} (then the page is not saved, and a log
     * line says so). Serializing stops once past the limit, so a large page is never written out whole;
     * {@code knownBytes}, when 0 or more, is the rows' size measured already (then a page over the limit isn't
     * serialized at all).
     */
    Optional<String> pageJson(String pageKey, Object data, long knownBytes) throws IOException {
        if (knownBytes > pageMaxBytes || pageMaxBytes <= 0) {
            LOGGER.info("page {} not saved: {} bytes of rows, over {} = {}", pageKey,
                    knownBytes >= 0 ? knownBytes : "some", pageMaxBytesName, pageMaxBytes);
            return Optional.empty();
        }
        final Optional<byte[]> json = com.yangdb.fuse.dispatcher.resource.PageBytes.serialize(mapper, data, pageMaxBytes);
        if (!json.isPresent()) {
            LOGGER.info("page {} not saved: more than {} bytes of rows, over {}", pageKey, pageMaxBytes, pageMaxBytesName);
            return Optional.empty();
        }
        return Optional.of(new String(json.get(), java.nio.charset.StandardCharsets.UTF_8));
    }

    @Override
    public Collection<QueryResource> getQueryResources(Predicate<String> predicate) {
        return getQueryResources().stream()
                .filter(p->predicate.test(p.getQueryMetadata().getName()))
                .collect(Collectors.toList());
    }

    @Override
    public Collection<QueryResource> getQueryResources() {
        while (true) {
            try {
                final SearchRequestBuilder search = client.prepareSearch(SYSTEM);
                final SearchResponse response = search.setQuery(SystemResourceKind.filter(SystemResourceKind.QUERY)).setSize(1000).get();
                return Arrays.asList(response.getHits().getHits()).stream()
                        .map(hit -> {
                            try {
                                return isExpired(hit.getSourceAsMap()) ? null : buildQueryResource(hit.getId(),hit.getSourceAsMap());
                            } catch (IOException e) {
                                e.printStackTrace();
                            }
                            return null;
                        }).filter(Objects::nonNull).collect(Collectors.toList());
            } catch (IndexNotFoundException e) {
                createSystemIndex();

            }
        }
    }

    QueryResource buildQueryResource(String id, Map hit) throws IOException {
        final String name = hit.get(NAME).toString();
        final String ttl = hit.get(TTL).toString();
        final String creationTime = hit.get(CREATION_TIME).toString();
        final Query query = mapper.readValue(hit.getOrDefault(QUERY, "{}").toString(), Query.class);
        final AsgQuery asgQuery = PlanCodec.relink(mapper.readValue(hit.getOrDefault(ASG, "{}").toString(), AsgQuery.class));
        final CreateQueryRequest request = mapper.readValue(hit.getOrDefault(REQUEST,"{}").toString(),CreateQueryRequest.class);
        //documents written before F35.1 carry no storage type: only _stored queries were saved then
        final CreateQueryRequest.StorageType storageType = hit.get(STORAGE_TYPE) != null ?
                CreateQueryRequest.StorageType.valueOf(hit.get(STORAGE_TYPE).toString()) : _stored;
        final QueryMetadata queryMetadata = new QueryMetadata(storageType, id, name, request.isSearchPlan(), Long.valueOf(creationTime), Long.valueOf(ttl));
        //F35.3b: the saved plan, on the nodes of the ASG read back; without one (saved before F35.3b, or a plan the codec
        // can't write) the query keeps answering 409 for a new cursor (Q46)
        final Optional<PlanWithCost<Plan, PlanDetailedCost>> plan = hit.get(PLAN) == null ? Optional.empty()
                : planCodec.decode(hit.get(PLAN).toString(), asgQuery);
        final QueryResource resource = new QueryResource(request, query, asgQuery, queryMetadata,
                plan.orElse(PlanWithCost.EMPTY_PLAN)).markRestored()
                .withOwner(hit.get(SystemResourceKind.OWNER) == null ? null : hit.get(SystemResourceKind.OWNER).toString());
        if (plan.isPresent() && hit.get(MAX_ROWS) != null)
            resource.withMaxRows(Integer.parseInt(hit.get(MAX_ROWS).toString()));
        return resource;
    }

    /**
     * a saved query that is not {@code _stored} lives for its ttl, like the in-memory one (the document is removed by
     * the expiry clean-up of F22.3 / F35.2; until then it is just not served), and longer while a cursor of it that may
     * move is read ({@link #extendQuery}). A document written before F35.3a has no expiry time, nor a storage type before F35.1
     */
    private static boolean isExpired(Map<String, Object> query) {
        final Object expiresAt = query.get(SystemResourceKind.EXPIRES_AT);
        if (expiresAt != null) return Long.parseLong(expiresAt.toString()) < System.currentTimeMillis();
        final Object storageType = query.get(STORAGE_TYPE);
        return storageType != null && !_stored.name().equals(storageType.toString())
                && Long.parseLong(query.get(CREATION_TIME).toString()) + Long.parseLong(query.get(TTL).toString()) < System.currentTimeMillis();
    }

    @Override
    public Optional<QueryResource> getQueryResource(String queryId) {
        try {
            final GetResponse response = client.prepareGet(SYSTEM, queryId).get();
            if (isQueryResource(response) && !isExpired(response.getSource()))
                return Optional.of(withSavedCursors(buildQueryResource(queryId, response.getSource())));
        } catch (IndexNotFoundException e) {
            final CreateIndexResponse response = createSystemIndex();
            if(response.isAcknowledged()) {
                final GetResponse created = client.prepareGet(SYSTEM, queryId).get();
                if (isQueryResource(created)) {
                    try {
                        return Optional.of(buildQueryResource(queryId, created.getSource()));
                    } catch (IOException e1) {
                        throw new RuntimeException(e1);
                    }
                }
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        return Optional.empty();
    }

    /**
     * the query's saved cursors, each without an iterator and with its state as seen from this engine task (F35.3a);
     * new cursor ids continue after theirs
     */
    private QueryResource withSavedCursors(QueryResource query) {
        final String queryId = query.getQueryMetadata().getId();
        final long now = System.currentTimeMillis();
        for (Map<String, Object> source : cursorSources(queryId)) {
            try {
                final CursorResource cursor = restoredCursor(source, now);
                query.addCursorResource(cursor.getCursorId(), cursor);
                query.continueCursorIdsAfter(cursor.getCursorId());
            } catch (IOException | NumberFormatException e) {
                LOGGER.warn("cursor of query {} not read back: {}", queryId, e.toString());
            }
        }
        return query;
    }

    private CursorResource restoredCursor(Map<String, Object> source, long now) throws IOException {
        final CursorDefinition definition = buildCursorDefinition(source);
        return CursorResource.restored(definition.getCursorId(), definition.getRequest(), definition.getTimeCreated(),
                restoredState(source, now)).withPosition(position(source));
    }

    private static CursorPosition position(Map<String, Object> source) {
        return source.get(POINT_IN_TIME) == null ? null : new CursorPosition(source.get(POINT_IN_TIME).toString(),
                ((Number) source.get(QUERY_CREATED)).longValue(), source.get(PAGES_RETURNED).toString(),
                ((Number) source.get(ROWS_DIGEST)).longValue(),
                source.get(FIRST_ROW) == null ? null : ((Number) source.get(FIRST_ROW)).longValue());
    }

    /**
     * the state of a saved cursor this engine task has no iterator for: done when it returned its last page, failed when
     * it is a projection that did (both stay); running
     * elsewhere when another engine task served it a page within the lease time; else interrupted (its engine task
     * restarted or stopped, or the document predates F35.3a)
     */
    String restoredState(Map<String, Object> source, long now) {
        final String state = String.valueOf(source.get(STATE));
        if (CursorResource.DONE.equals(state) || CursorResource.FAILED.equals(state)) return state;
        final Object engine = source.get(SystemResourceKind.ENGINE);
        return engine != null && !engineId.equals(engine.toString()) && heartbeat(source) + cursorLeaseMillis > now ?
                CursorResource.RUNNING_ELSEWHERE : CursorResource.INTERRUPTED;
    }

    /** 0 in a document that predates F35.3a */
    private static long heartbeat(Map<String, Object> source) {
        final Object heartbeat = source.get(SystemResourceKind.HEARTBEAT);
        return heartbeat == null ? 0 : Long.parseLong(heartbeat.toString());
    }

    @Override
    public boolean addQueryResource(QueryResource queryResource) {
        try {
            ensureSystemIndex();
            IndexResponse response = client.prepareIndex(SYSTEM).setId(queryResource.getQueryMetadata().getId())
                    .setSource(withOwner(jsonBuilder()
                            .startObject())
                            .field(SystemResourceKind.FIELD, SystemResourceKind.QUERY)
                            .field(NAME, queryResource.getQueryMetadata().getName())
                            .field(TTL, queryResource.getQueryMetadata().getTtl())
                            .field(CREATION_TIME, queryResource.getQueryMetadata().getCreationTime())
                            .field(REQUEST, mapper.writeValueAsString(queryResource.getRequest()))
                            .field(QUERY, mapper.writeValueAsString(queryResource.getQuery()))
                            .field(ASG, mapper.writeValueAsString(queryResource.getAsgQuery()))
                            .field(STORAGE_TYPE, String.valueOf(queryResource.getQueryMetadata().getStorageType()))
                            .field(PLAN, planJson(queryResource))
                            .field(MAX_ROWS, queryResource.getMaxRows())
                            .field(SystemResourceKind.EXPIRES_AT, pageExpiresAt(queryResource.getQueryMetadata(),
                                    queryResource.getQueryMetadata().getCreationTime()))
                            .endObject()
                    ).execute().actionGet();
            return response.status() == RestStatus.CREATED || response.status() == RestStatus.OK;
        } catch (IndexNotFoundException e) {
            createSystemIndex();

        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return false;
    }

    /**
     * the chosen plan in the form of {@link PlanCodec} (F35.3b), or null when it has none or one the codec can't write,
     * or the query has inner queries (they are not read back with it). The query is still saved; read back, it answers
     * 409 for a new cursor.
     */
    String planJson(QueryResource queryResource) {
        try {
            if (queryResource.getExecutionPlan() == null || queryResource.getExecutionPlan() == PlanWithCost.EMPTY_PLAN)
                return null;
            if (queryResource.getInnerQueryResources().iterator().hasNext()) {
                LOGGER.info("query {} plan not saved: it has inner queries", queryResource.getQueryMetadata().getId());
                return null;
            }
            return planCodec.encodeOrThrow(queryResource.getExecutionPlan(), queryResource.getAsgQuery());
        } catch (Exception e) {
            LOGGER.info("query {} plan not saved, a new cursor on it after a restart answers 409: {}",
                    queryResource.getQueryMetadata().getId(), e.getMessage());
            return null;
        }
    }

    /**
     * the saved plan JSON of a query (F35.1; the form of {@link PlanCodec} since F35.3b), if the query was saved with one
     */
    public Optional<String> getSavedPlan(String queryId) {
        final GetResponse response = client.prepareGet(SYSTEM, queryId).get();
        if (!isQueryResource(response) || response.getSource().get(PLAN) == null) return Optional.empty();
        return Optional.of(response.getSource().get(PLAN).toString());
    }

    /** also true for a document of another kind (ids are shared in the system index): a query must not overwrite it */
    @Override
    public boolean isOwnedByAnother(String queryId, String caller) {
        final GetResponse response;
        try {
            response = client.prepareGet(SYSTEM, queryId).get();
        } catch (IndexNotFoundException e) {
            return false;
        }
        if (!response.isExists()) return false;
        if (!isQueryResource(response)) return true;
        final Object owner = response.getSource().get(SystemResourceKind.OWNER);
        return owner != null && !owner.equals(caller) && !isExpired(response.getSource());
    }

    @Override
    public boolean deleteQueryResource(String queryId) {
        //only delete a stored query (ids are shared by every kind of document in the untyped system index)
        if (!isQueryResource(client.prepareGet(SYSTEM, queryId).get()))
            return false;
        final DeleteResponse response = client.prepareDelete(SYSTEM, queryId).get();
        //its cursors and pages too (F35.3a: cursors, so none is listed again)
        deleteDocuments(idQuery(QUERY_ID, queryId), SystemResourceKind.PAGE, SystemResourceKind.CURSOR);
        return response.status() == RestStatus.OK;
    }

    /**
     * delete the saved pages that match (F35.2): a search for their ids, then a bulk delete, in rounds of
     * {@link #DELETE_BATCH}. Not delete-by-query: that needs OpenSearch's reindex module, which an embedded node lacks.
     *
     * @return the number of pages deleted
     */
    private long deletePages(org.opensearch.index.query.QueryBuilder which) {
        return deleteDocuments(which, SystemResourceKind.PAGE);
    }

    /**
     * delete the documents of these kinds that match, as {@link #deletePages} does
     */
    private long deleteDocuments(org.opensearch.index.query.QueryBuilder which, String... kinds) {
        long deleted = 0;
        try {
            //pages written in the last second are found too
            client.admin().indices().prepareRefresh(SYSTEM).get();
            while (true) {
                final SearchResponse response = client.prepareSearch(SYSTEM)
                        .setQuery(boolQuery()
                                .filter(org.opensearch.index.query.QueryBuilders.termsQuery(SystemResourceKind.FIELD, kinds))
                                .filter(which))
                        .setFetchSource(false)
                        .setSize(DELETE_BATCH).get();
                final org.opensearch.search.SearchHit[] hits = response.getHits().getHits();
                if (hits.length == 0) return deleted;
                final org.opensearch.action.bulk.BulkRequestBuilder bulk = client.prepareBulk()
                        .setRefreshPolicy(org.opensearch.action.support.WriteRequest.RefreshPolicy.IMMEDIATE);
                for (org.opensearch.search.SearchHit hit : hits)
                    bulk.add(client.prepareDelete(SYSTEM, hit.getId()));
                final org.opensearch.action.bulk.BulkResponse result = bulk.get();
                long round = 0;
                for (org.opensearch.action.bulk.BulkItemResponse item : result.getItems())
                    if (!item.isFailed()) round++;
                deleted += round;
                //nothing deleted this round: stop rather than loop on the same documents
                if (round == 0 || hits.length < DELETE_BATCH) return deleted;
            }
        } catch (IndexNotFoundException e) {
            return deleted;
        }
    }

    /**
     * a stored query document: exists and is of kind {@link SystemResourceKind#QUERY} (or a legacy 1.3-era document
     * without a kind, which was written under the former "resource" mapping type)
     */
    private static boolean isQueryResource(GetResponse response) {
        return response.isExists() && SystemResourceKind.matches(response.getSource(), SystemResourceKind.QUERY);
    }

    /**
     * create the system index with an untyped mapping that maps the resource kind as a keyword
     */
    private CreateIndexResponse createSystemIndex() {
        return createSystemIndex(this.client);
    }

    /**
     * create {@code fuse_system} with the current mapping (also used by the API key store)
     */
    static CreateIndexResponse createSystemIndex(Client client) {
        return createSystemIndex(client, ActiveShardCount.ALL);
    }

    static CreateIndexResponse createSystemIndex(Client client, ActiveShardCount waitFor) {
        return client.admin().indices()
                .create(new CreateIndexRequest()
                        .waitForActiveShards(waitFor)
                        .index(SYSTEM)
                        .mapping(SystemResourceKind.mapping())).actionGet();
    }

    /**
     * the caller of the current request as the document's owner (F1a), when authentication is on
     */
    private static org.opensearch.core.xcontent.XContentBuilder withOwner(org.opensearch.core.xcontent.XContentBuilder builder) throws IOException {
        final String owner = com.yangdb.fuse.dispatcher.resource.store.ResourceOwner.current();
        return owner == null ? builder : builder.field(SystemResourceKind.OWNER, owner);
    }

    /**
     * create {@code fuse_system} with its mapping before the first write, if it is missing: an index write on a
     * missing index makes OpenSearch create it with a dynamic mapping, where the ids are analysed text and an id
     * with a hyphen ({@code rec-restore}) never matches a term query, so the query's cursors are not found again
     * after a restart (a 500 on the page routes, not the 409 of F35.3a)
     */
    private void ensureSystemIndex() {
        if (systemIndexChecked) return;
        try {
            //the primary is enough to write: waiting for every copy stalls the write on a single node with replicas
            if (!client.admin().indices().prepareExists(SYSTEM).get().isExists())
                createSystemIndex(client, ActiveShardCount.DEFAULT);
        } catch (org.opensearch.ResourceAlreadyExistsException e) {
            //another engine task created it
        }
        systemIndexChecked = true;
    }

    private volatile boolean systemIndexChecked;

    /**
     * an id field matched exactly, also in a {@code fuse_system} index created with a dynamic mapping (its ids are
     * text, with the exact value in the {@code .keyword} sub-field), so a deployment that has one keeps working
     */
    static org.opensearch.index.query.QueryBuilder idQuery(String field, String value) {
        return boolQuery().minimumShouldMatch(1)
                .should(termQuery(field, value))
                .should(termQuery(field + ".keyword", value));
    }

    private static String cursorDocId(String queryId, String cursorId) {
        return queryId + "/" + cursorId;
    }

    /**
     * a saved cursor: its request and state. The iterator itself is not saved (layer 3 of F35 rebuilds it).
     */
    public static final class CursorDefinition {
        private final String queryId;
        private final String cursorId;
        private final CreateCursorRequest request;
        private final String state;
        private final long timeCreated;

        CursorDefinition(String queryId, String cursorId, CreateCursorRequest request, String state, long timeCreated) {
            this.queryId = queryId;
            this.cursorId = cursorId;
            this.request = request;
            this.state = state;
            this.timeCreated = timeCreated;
        }

        public String getQueryId() { return queryId; }
        public String getCursorId() { return cursorId; }
        public CreateCursorRequest getRequest() { return request; }
        public String getState() { return state; }
        public long getTimeCreated() { return timeCreated; }
    }

    /**
     * a saved cursor definition (F35.1); empty when none, or when the document is of another kind
     */
    public Optional<CursorDefinition> getCursorDefinition(String queryId, String cursorId) {
        try {
            final GetResponse response = client.prepareGet(SYSTEM, cursorDocId(queryId, cursorId)).get();
            if (!response.isExists() || !SystemResourceKind.isExactly(response.getSource(), SystemResourceKind.CURSOR))
                return Optional.empty();
            return Optional.of(buildCursorDefinition(response.getSource()));
        } catch (IndexNotFoundException e) {
            return Optional.empty();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * the saved cursors of a query (F35.1)
     */
    public Collection<CursorDefinition> getCursorDefinitions(String queryId) {
        try {
            final List<CursorDefinition> result = new ArrayList<>();
            for (Map<String, Object> source : cursorSources(queryId))
                result.add(buildCursorDefinition(source));
            return result;
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * the saved cursor documents of a query
     */
    private List<Map<String, Object>> cursorSources(String queryId) {
        try {
            final SearchResponse response = client.prepareSearch(SYSTEM)
                    .setQuery(boolQuery()
                            .filter(termQuery(SystemResourceKind.FIELD, SystemResourceKind.CURSOR))
                            .filter(idQuery(QUERY_ID, queryId)))
                    .setSize(1000).get();
            final List<Map<String, Object>> result = new ArrayList<>();
            for (org.opensearch.search.SearchHit hit : response.getHits().getHits())
                result.add(hit.getSourceAsMap());
            return result;
        } catch (IndexNotFoundException e) {
            return Collections.emptyList();
        }
    }

    private CursorDefinition buildCursorDefinition(Map<String, Object> source) throws IOException {
        final CreateCursorRequest request = mapper.readValue(source.getOrDefault(REQUEST, "{}").toString(), CreateCursorRequest.class);
        return new CursorDefinition(source.get(QUERY_ID).toString(), source.get(CURSOR_ID).toString(), request,
                String.valueOf(source.get(STATE)), Long.parseLong(String.valueOf(source.get(CREATION_TIME))));
    }

    @Override
    public boolean addCursorResource(String queryId, CursorResource cursorResource) {
        return addCursorResource(queryId, cursorResource, null);
    }

    /**
     * save a cursor (F35.1) with the engine task that holds it, a first heartbeat, and its query's expiry (F35.3a)
     */
    @Override
    public boolean addCursorResource(String queryId, CursorResource cursorResource, QueryMetadata query) {
        try {
            ensureSystemIndex();
            final long created = cursorResource.getTimeCreated().getTime();
            final long now = System.currentTimeMillis();
            final CursorPosition position = cursorResource.getPosition();
            IndexResponse response = client.prepareIndex(SYSTEM)
                    .setId(cursorDocId(queryId, cursorResource.getCursorId()))
                    .setSource(withOwner(jsonBuilder()
                            .startObject())
                            .field(SystemResourceKind.FIELD, SystemResourceKind.CURSOR)
                            .field(QUERY_ID, queryId)
                            .field(CURSOR_ID, cursorResource.getCursorId())
                            .field(STATE, CURSOR_OPEN)
                            .field(CREATION_TIME, created)
                            .field(REQUEST, mapper.writeValueAsString(cursorResource.getCursorRequest()))
                            .field(SystemResourceKind.ENGINE, engineId)
                            .field(SystemResourceKind.HEARTBEAT, now)
                            .field(POINT_IN_TIME, position == null ? null : position.getPointInTime())
                            .field(QUERY_CREATED, position == null ? null : position.getQueryCreated())
                            .field(PAGES_RETURNED, position == null ? null : position.getPages())
                            .field(ROWS_DIGEST, position == null ? null : position.getDigest())
                            .field(SystemResourceKind.EXPIRES_AT, query == null ? null : pageExpiresAt(query, query.getCreationTime()))
                            .endObject())
                    .execute().actionGet();
            if (position != null) cursorResource.withLease(new CursorLease(response.getSeqNo(), response.getPrimaryTerm(), now, 0,
                    query == null ? 0 : query.getCreationTime()));
            return response.status() == RestStatus.CREATED || response.status() == RestStatus.OK;
        } catch (IndexNotFoundException e) {
            createSystemIndex();
            return addCursorResource(queryId, cursorResource, query);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public boolean deleteCursorResource(String queryId, String cursorId) {
        try {
            //by kind only: a cursor is deleted even if its request can't be read back
            final GetResponse cursor = client.prepareGet(SYSTEM, cursorDocId(queryId, cursorId)).get();
            if (!cursor.isExists() || !SystemResourceKind.isExactly(cursor.getSource(), SystemResourceKind.CURSOR))
                return false;
            final boolean deleted = client.prepareDelete(SYSTEM, cursorDocId(queryId, cursorId)).get().status() == RestStatus.OK;
            deletePages(boolQuery().filter(idQuery(QUERY_ID, queryId)).filter(idQuery(CURSOR_ID, cursorId)));
            return deleted;
        } catch (IndexNotFoundException e) {
            return false;
        }
    }

    /**
     * a saved cursor, without an iterator, with its state as seen from this engine task (F35.3a), and its position and
     * lease (F35.3b); empty when it is gone or expired. Read by its document id, so a cursor another task made just now is found.
     */
    @Override
    public Optional<CursorResource> getCursorResource(String queryId, String cursorId) {
        try {
            final GetResponse response = client.prepareGet(SYSTEM, cursorDocId(queryId, cursorId)).get();
            if (!response.isExists() || !SystemResourceKind.isExactly(response.getSource(), SystemResourceKind.CURSOR))
                return Optional.empty();
            final long now = System.currentTimeMillis();
            //it expires with its query, before a sweep deletes it
            final Object expiresAt = response.getSource().get(SystemResourceKind.EXPIRES_AT);
            if (expiresAt != null && Long.parseLong(expiresAt.toString()) < now) return Optional.empty();
            final long last = heartbeat(response.getSource());
            return Optional.of(restoredCursor(response.getSource(), now)
                    .withLease(new CursorLease(response.getSeqNo(), response.getPrimaryTerm(), last, last + cursorLeaseMillis - now, 0)));
        } catch (IndexNotFoundException e) {
            return Optional.empty();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * the heartbeat is written again once a third of the lease has passed, so a cursor paged quickly costs one write a
     * page, as before F35.3b
     */
    @Override
    public boolean renewCursor(QueryMetadata query, CursorResource cursor) {
        synchronized (cursor) {
            return cursor.getLease() == null
                    || System.currentTimeMillis() - cursor.getLease().getHeartbeat() < cursorLeaseMillis / 3
                    || writeAsHolder(query, cursor, new HashMap<>());
        }
    }

    @Override
    public boolean saveCursor(QueryMetadata query, CursorResource cursor) {
        final Map<String, Object> doc = new HashMap<>();
        doc.put(STATE, cursor.getState());
        doc.put(PAGES_RETURNED, cursor.getPosition().getPages());
        doc.put(ROWS_DIGEST, cursor.getPosition().getDigest());
        if (cursor.getPosition().getFirstRow() != null) doc.put(FIRST_ROW, cursor.getPosition().getFirstRow());
        synchronized (cursor) {
            //a heartbeat may have found the document gone just now
            return cursor.getLease() == null || writeAsHolder(query, cursor, doc);
        }
    }

    /**
     * update the cursor's document as the task that holds it, on condition that nobody else wrote it since this task
     * last did or read it. The document gone (deleted, or swept with its expired query) is no conflict: no other task
     * can find the cursor then, and this one reads on without a lease.
     *
     * @return false when another engine task holds the cursor
     */
    private boolean writeAsHolder(QueryMetadata query, CursorResource cursor, Map<String, Object> doc) {
        final long now = System.currentTimeMillis();
        final Long expiresAt = pageExpiresAt(query, now);
        final boolean extend = expiresAt != null && now - cursor.getLease().getQueryExtended() >= cursorLeaseMillis / 3;
        //before the cursor's: a cursor can't be found without its query
        final long queryExtended = extend && extendQuery(query, expiresAt) ? now : cursor.getLease().getQueryExtended();
        doc.put(SystemResourceKind.EXPIRES_AT, expiresAt);
        doc.put(SystemResourceKind.ENGINE, engineId);
        doc.put(SystemResourceKind.HEARTBEAT, now);
        final String id = cursorDocId(query.getId(), cursor.getCursorId());
        long seqNo = cursor.getLease().getSeqNo();
        long primaryTerm = cursor.getLease().getPrimaryTerm();
        while (true) {
            try {
                final org.opensearch.action.update.UpdateResponse response = client.prepareUpdate(SYSTEM, id).setDoc(doc)
                        .setIfSeqNo(seqNo).setIfPrimaryTerm(primaryTerm).get();
                cursor.withLease(new CursorLease(response.getSeqNo(), response.getPrimaryTerm(), now, 0, queryExtended));
                return true;
            } catch (RuntimeException e) {
                final RestStatus status = org.opensearch.ExceptionsHelper.status(e);
                if (status == RestStatus.NOT_FOUND) {
                    cursor.withLease(null);
                    return true;
                }
                //this task's own write moves the document on too, when its answer was lost
                final GetResponse current = client.prepareGet(SYSTEM, id).get();
                final boolean held = current.isExists() && engineId.equals(current.getSource().get(SystemResourceKind.ENGINE));
                if (held && doc.entrySet().stream().allMatch(field -> isSame(field.getValue(), current.getSource().get(field.getKey())))) {
                    cursor.withLease(new CursorLease(current.getSeqNo(), current.getPrimaryTerm(), now, 0, queryExtended));
                    return true;
                }
                if (status != RestStatus.CONFLICT) throw e;
                if (!held) return false;
                seqNo = current.getSeqNo();
                primaryTerm = current.getPrimaryTerm();
            }
        }
    }

    /**
     * the query expires at {@code expiresAt}: one that is read for longer than its ttl is still found by another engine
     * task, as it is kept in memory by its use. Not a query posted since under the same id, which has its own ttl.
     *
     * @return false when it was not written: the cursor is still held, and its next write tries again
     */
    private boolean extendQuery(QueryMetadata query, long expiresAt) {
        try {
            final GetResponse saved = client.prepareGet(SYSTEM, query.getId()).setFetchSource(CREATION_TIME, null).get();
            if (saved.isExists() && isSame(query.getCreationTime(), saved.getSource().get(CREATION_TIME))) {
                //another cursor of the query may move it at the same time
                client.prepareUpdate(SYSTEM, query.getId()).setDoc(SystemResourceKind.EXPIRES_AT, expiresAt).setRetryOnConflict(3).get();
            }
            return true;
        } catch (RuntimeException e) {
            LOGGER.warn("expiry of query {} not moved: {}", query.getId(), e.toString());
            return false;
        }
    }

    /** a number read back from a document may be an Integer where a Long was written */
    private static boolean isSame(Object written, Object read) {
        return String.valueOf(written).equals(String.valueOf(read));
    }

    @Override
    public Runnable keepCursorAlive(QueryMetadata query, CursorResource cursor) {
        final long interval = Math.max(100, cursorLeaseMillis / 3);
        final java.util.concurrent.ScheduledFuture<?> beat = HEARTBEATS.scheduleWithFixedDelay(() -> {
            try {
                if (renewCursor(query, cursor)) {
                    PointInTimes.extend(PointInTimes.cursorContext(query.getId(), cursor.getCursorId()));
                }
            } catch (RuntimeException e) {
                //the write after the page tells whether the cursor is still held
                LOGGER.warn("heartbeat of cursor {}/{} not written: {}", query.getId(), cursor.getCursorId(), e.toString());
            }
        }, interval, interval, java.util.concurrent.TimeUnit.MILLISECONDS);
        return () -> beat.cancel(false);
    }

    /**
     * asked before a Point in Time is deleted, so not knowing counts as no: another engine task may read on with it, and
     * it closes by itself when its keep-alive ends. A cursor with no document counts as this task's: it was never saved,
     * or was deleted, and no task can take it over.
     */
    @Override
    public boolean holdsCursor(String queryId, String cursorId) {
        try {
            final GetResponse response = client.prepareGet(SYSTEM, cursorDocId(queryId, cursorId)).get();
            return !response.isExists() || engineId.equals(response.getSource().get(SystemResourceKind.ENGINE));
        } catch (RuntimeException e) {
            LOGGER.warn("holder of cursor {}/{} not known: {}", queryId, cursorId, e.toString());
            return false;
        }
    }

    /**
     * this engine task served the cursor a page: renew its heartbeat and record its state (F35.3a); false when the
     * cursor isn't saved
     */
    @Override
    public boolean updateCursor(String queryId, String cursorId, String state) {
        try {
            final Map<String, Object> doc = new HashMap<>();
            doc.put(STATE, state);
            doc.put(SystemResourceKind.ENGINE, engineId);
            doc.put(SystemResourceKind.HEARTBEAT, System.currentTimeMillis());
            //F35.3b: this task pages the cursor without a lease, as when it did not hear that the cursor was saved: the
            //saved position is not kept up, and another task must not go on from it
            if (!CursorResource.DONE.equals(state)) doc.put(POINT_IN_TIME, null);
            return client.prepareUpdate(SYSTEM, cursorDocId(queryId, cursorId)).setDoc(doc).get().status() == RestStatus.OK;
        } catch (IndexNotFoundException | org.opensearch.index.engine.DocumentMissingException e) {
            return false;
        }
    }

    /**
     * the saved pages of a cursor, oldest first, without their rows (F35.3a); expired pages are left out
     */
    @Override
    public List<PageResource> getPageResources(String queryId, String cursorId) {
        try {
            final SearchResponse response = client.prepareSearch(SYSTEM)
                    .setQuery(boolQuery()
                            .filter(termQuery(SystemResourceKind.FIELD, SystemResourceKind.PAGE))
                            .filter(idQuery(QUERY_ID, queryId))
                            .filter(idQuery(CURSOR_ID, cursorId)))
                    .setFetchSource(null, new String[]{DATA})
                    .setSize(1000).get();
            final long now = System.currentTimeMillis();
            final List<Map<String, Object>> sources = new ArrayList<>();
            for (org.opensearch.search.SearchHit hit : response.getHits().getHits()) {
                final Object expiresAt = hit.getSourceAsMap().get(SystemResourceKind.EXPIRES_AT);
                if (expiresAt == null || Long.parseLong(expiresAt.toString()) >= now)
                    sources.add(hit.getSourceAsMap());
            }
            sources.sort(Comparator.comparingLong((Map<String, Object> source) -> Long.parseLong(String.valueOf(source.get(CREATION_TIME))))
                    .thenComparingLong(source -> pageNumber(String.valueOf(source.get(PAGE_ID)))));
            final List<PageResource> pages = new ArrayList<>();
            for (Map<String, Object> source : sources)
                pages.add(buildPageResource(source));
            return pages;
        } catch (IndexNotFoundException e) {
            return Collections.emptyList();
        } catch (IOException | ClassNotFoundException e) {
            LOGGER.warn("pages of cursor {}/{} not read back: {}", queryId, cursorId, e.toString());
            return Collections.emptyList();
        }
    }

    private static long pageNumber(String pageId) {
        try {
            return Long.parseLong(pageId);
        } catch (NumberFormatException e) {
            return Long.MAX_VALUE;
        }
    }

    private static String pageDocId(String queryId, String cursorId, String pageId) {
        return queryId + "/" + cursorId + "/" + pageId;
    }

    /**
     * when a page of this query may be deleted: its creation time plus the query's ttl; never for a stored query or
     * a ttl of 0 or less (the in-memory store keeps those until they're deleted too)
     */
    static Long pageExpiresAt(QueryMetadata query, long pageCreated) {
        if (query == null || query.getStorageType() == _stored || query.getTtl() <= 0) return null;
        return pageCreated + query.getTtl();
    }

    /**
     * a finished page saved by any engine (F35.2); empty when none, when it has expired, or when the document is of
     * another kind
     */
    @Override
    public Optional<PageResource> getPageResource(String queryId, String cursorId, String pageId) {
        try {
            final GetResponse response = client.prepareGet(SYSTEM, pageDocId(queryId, cursorId, pageId)).get();
            if (!response.isExists() || !SystemResourceKind.isExactly(response.getSource(), SystemResourceKind.PAGE))
                return Optional.empty();
            final Map<String, Object> source = response.getSource();
            final Object expiresAt = source.get(SystemResourceKind.EXPIRES_AT);
            if (expiresAt != null && Long.parseLong(expiresAt.toString()) < System.currentTimeMillis())
                return Optional.empty();
            return Optional.of(buildPageResource(source));
        } catch (IndexNotFoundException e) {
            return Optional.empty();
        } catch (IOException | ClassNotFoundException e) {
            LOGGER.warn("page {}/{}/{} not read back: {}", queryId, cursorId, pageId, e.toString());
            return Optional.empty();
        }
    }

    private PageResource<Object> buildPageResource(Map<String, Object> source) throws IOException, ClassNotFoundException {
        Object data = null;
        if (source.get(DATA) != null && source.get(DATA_TYPE) != null) {
            final Class<?> type = Class.forName(source.get(DATA_TYPE).toString());
            //only result types are read back: the class name comes from the index
            if (!QueryResultBase.class.isAssignableFrom(type))
                throw new IOException("not a result type: " + type.getName());
            //the rows' entities and relationships are generic parameters: read them as the engine's own types
            data = type.getTypeParameters().length == 2 && AssignmentsQueryResult.class.isAssignableFrom(type) ?
                    mapper.readValue(source.get(DATA).toString(),
                            mapper.getTypeFactory().constructParametricType(type, Entity.class, Relationship.class)) :
                    mapper.readValue(source.get(DATA).toString(), type);
        }
        return new PageResource<>(source.get(PAGE_ID).toString(), data,
                ((Number) source.get(REQUESTED_SIZE)).intValue(), ((Number) source.get(EXECUTION_TIME)).longValue())
                .withActualSize(((Number) source.get(ACTUAL_SIZE)).intValue())
                .available();
    }

    /**
     * a page is saved with its query's ttl; without the query it can't be given one, so it is saved only if the query
     * document is found here
     */
    @Override
    public boolean addPageResource(String queryId, String cursorId, PageResource pageResource) {
        final Optional<QueryResource> query = getQueryResource(queryId);
        return query.isPresent() && addPageResource(queryId, cursorId, pageResource, query.get().getQueryMetadata());
    }

    /**
     * save a finished page (F35.2): its rows in the REST response's JSON, keyed by query, cursor and page id
     */
    @Override
    public boolean addPageResource(String queryId, String cursorId, PageResource pageResource, QueryMetadata query) {
        try {
            final long created = pageResource.getTimeCreated().getTime();
            final Object data = pageResource.getData();
            final String pageKey = pageDocId(queryId, cursorId, pageResource.getPageId());
            final Optional<String> json = data == null ? Optional.empty() : pageJson(pageKey, data, pageResource.getDataBytes());
            if (data != null && !json.isPresent()) return false;
            ensureSystemIndex();
            IndexResponse response = client.prepareIndex(SYSTEM)
                    .setId(pageDocId(queryId, cursorId, pageResource.getPageId()))
                    .setSource(jsonBuilder()
                            .startObject()
                            .field(SystemResourceKind.FIELD, SystemResourceKind.PAGE)
                            .field(QUERY_ID, queryId)
                            .field(CURSOR_ID, cursorId)
                            .field(PAGE_ID, pageResource.getPageId())
                            .field(CREATION_TIME, created)
                            .field(SystemResourceKind.EXPIRES_AT, pageExpiresAt(query, created))
                            .field(REQUESTED_SIZE, pageResource.getRequestedSize())
                            .field(ACTUAL_SIZE, pageResource.getActualSize())
                            .field(EXECUTION_TIME, pageResource.getExecutionTime())
                            .field(DATA_TYPE, data == null ? null : data.getClass().getName())
                            .field(DATA, json.orElse(null))
                            .endObject())
                    .execute().actionGet();
            return response.status() == RestStatus.CREATED || response.status() == RestStatus.OK;
        } catch (IndexNotFoundException e) {
            createSystemIndex();
            return addPageResource(queryId, cursorId, pageResource, query);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public boolean deletePageResource(String queryId, String cursorId, String pageId) {
        try {
            final String id = pageDocId(queryId, cursorId, pageId);
            final GetResponse response = client.prepareGet(SYSTEM, id).get();
            if (!response.isExists() || !SystemResourceKind.isExactly(response.getSource(), SystemResourceKind.PAGE))
                return false;
            return client.prepareDelete(SYSTEM, id).get().status() == RestStatus.OK;
        } catch (IndexNotFoundException e) {
            return false;
        }
    }

    /**
     * delete every saved page, query and cursor whose expiry time has passed (F35.2, F35.3a); called by F22.3's
     * clean-up ({@code DELETE /fuse/projection?olderThan=}). Stored queries and their cursors and pages have no expiry
     * time and stay, and so do query and cursor documents written before F35.3a.
     */
    @Override
    public long deleteExpiredPages(long now) {
        return deleteDocuments(rangeQuery(SystemResourceKind.EXPIRES_AT).lt(now),
                SystemResourceKind.PAGE, SystemResourceKind.CURSOR, SystemResourceKind.QUERY)
                + deleteExpiredLegacyQueries(now);
    }

    /**
     * F35.4: a query document written before F35.3a has no {@code expiresAt}, but it has its creation time and ttl,
     * so it expires at their sum, with its cursors and pages. A {@code _stored} query never expires, and neither does
     * a document without a storage type (written before F35.1, when only stored queries were saved). Cursor documents
     * written before F35.3a carry no ttl and can't be told from a stored query's cursors, so they are left until
     * their query is deleted.
     */
    private long deleteExpiredLegacyQueries(long now) {
        long deleted = 0;
        try {
            final java.util.List<String> expired = new java.util.ArrayList<>();
            for (org.opensearch.search.SearchHit hit : client.prepareSearch(SYSTEM)
                    .setQuery(boolQuery()
                            .filter(termQuery(SystemResourceKind.FIELD, SystemResourceKind.QUERY))
                            .filter(org.opensearch.index.query.QueryBuilders.existsQuery(STORAGE_TYPE))
                            .mustNot(org.opensearch.index.query.QueryBuilders.existsQuery(SystemResourceKind.EXPIRES_AT))
                            .mustNot(termQuery(STORAGE_TYPE, String.valueOf(_stored))))
                    .setFetchSource(new String[]{TTL, CREATION_TIME}, null)
                    .setSize(DELETE_BATCH).get().getHits().getHits()) {
                final Object ttl = hit.getSourceAsMap().get(TTL);
                final Object created = hit.getSourceAsMap().get(CREATION_TIME);
                if (ttl != null && created != null && Long.parseLong(ttl.toString()) > 0
                        && Long.parseLong(created.toString()) + Long.parseLong(ttl.toString()) < now)
                    expired.add(hit.getId());
            }
            for (String queryId : expired) {
                //its cursors and pages first: a query gone but its cursors left would be listed as orphans
                deleted += deleteDocuments(idQuery(QUERY_ID, queryId), SystemResourceKind.PAGE, SystemResourceKind.CURSOR);
                if (client.prepareDelete(SYSTEM, queryId).get().status() == RestStatus.OK) deleted++;
            }
        } catch (IndexNotFoundException e) {
            return deleted;
        }
        return deleted;
    }

    @Override
    public boolean test(CreateQueryRequest.StorageType type) {
        return type.equals(_stored);
    }
}
