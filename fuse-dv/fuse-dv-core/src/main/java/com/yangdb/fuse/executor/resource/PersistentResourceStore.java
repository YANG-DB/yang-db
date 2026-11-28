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
import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.PageResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.ResourceStore;
import com.yangdb.fuse.dispatcher.resource.store.SystemResourceKind;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.query.QueryMetadata;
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
import static org.opensearch.index.query.QueryBuilders.matchAllQuery;

public class PersistentResourceStore implements ResourceStore {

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
    /**
     * the former mapping type of the stored queries; OpenSearch 2.x has no types, the documents carry
     * {@link SystemResourceKind#FIELD} = {@link SystemResourceKind#QUERY} instead
     */
    public static final String RESOURCE = "resource";
    private Client client;
    private ObjectMapper mapper;

    @Inject
    public PersistentResourceStore(Provider<Client> client, ObjectMapper mapper, Set<CompositeCursorFactory.Binding> cursorBindings) {
        this.client = client.get();
        this.mapper = mapper;
        SimpleModule module = new SimpleModule();
        module.addDeserializer(CreateCursorRequest.class, new CreateCursorRequestDeserializer(cursorBindings));
        mapper.registerModules(module);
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
                final SearchResponse response = search.setQuery(SystemResourceKind.filter(SystemResourceKind.QUERY)).get();
                return Arrays.asList(response.getHits().getHits()).stream()
                        .map(hit -> {
                            try {
                                return buildQueryResource(hit.getId(),hit.getSourceAsMap());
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

    private QueryResource buildQueryResource(String id, Map hit) throws IOException {
        final String name = hit.get(NAME).toString();
        final String ttl = hit.get(TTL).toString();
        final String creationTime = hit.get(CREATION_TIME).toString();
        final Query query = mapper.readValue(hit.getOrDefault(QUERY, "{}").toString(), Query.class);
        final AsgQuery asgQuery = mapper.readValue(hit.getOrDefault(ASG, "{}").toString(), AsgQuery.class);
        final CreateQueryRequest request = mapper.readValue(hit.getOrDefault(REQUEST,"{}").toString(),CreateQueryRequest.class);
        final QueryMetadata queryMetadata = new QueryMetadata(_stored, id, name, request.isSearchPlan(), Long.valueOf(creationTime), Long.valueOf(ttl));
        return new QueryResource(request, query, asgQuery, queryMetadata, PlanWithCost.EMPTY_PLAN);
    }

    @Override
    public Optional<QueryResource> getQueryResource(String queryId) {
        try {
            final GetResponse response = client.prepareGet(SYSTEM, queryId).get();
            if (isQueryResource(response))
                return Optional.of(buildQueryResource(queryId, response.getSource()));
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

    @Override
    public boolean addQueryResource(QueryResource queryResource) {
        try {
            IndexResponse response = client.prepareIndex(SYSTEM).setId(queryResource.getQueryMetadata().getId())
                    .setSource(jsonBuilder()
                            .startObject()
                            .field(SystemResourceKind.FIELD, SystemResourceKind.QUERY)
                            .field(NAME, queryResource.getQueryMetadata().getName())
                            .field(TTL, queryResource.getQueryMetadata().getTtl())
                            .field(CREATION_TIME, queryResource.getQueryMetadata().getCreationTime())
                            .field(REQUEST, mapper.writeValueAsString(queryResource.getRequest()))
                            .field(QUERY, mapper.writeValueAsString(queryResource.getQuery()))
                            .field(ASG, mapper.writeValueAsString(queryResource.getAsgQuery()))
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

    @Override
    public boolean deleteQueryResource(String queryId) {
        //only delete a stored query (ids are shared by every kind of document in the untyped system index)
        if (!isQueryResource(client.prepareGet(SYSTEM, queryId).get()))
            return false;
        final DeleteResponse response = client.prepareDelete(SYSTEM, queryId).get();
        return response.status() == RestStatus.OK;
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
        return this.client.admin().indices()
                .create(new CreateIndexRequest()
                        .waitForActiveShards(ActiveShardCount.ALL)
                        .index(SYSTEM)
                        .mapping(SystemResourceKind.mapping())).actionGet();
    }

    /**
     * ----------NOT-IMPLEMENTED-----NOT-IMPLEMENTED-----NOT-IMPLEMENTED--------------------------------------------
     **/
    @Override
    public Optional<CursorResource> getCursorResource(String queryId, String cursorId) {
        return Optional.empty();
    }

    @Override
    public Optional<PageResource> getPageResource(String queryId, String cursorId, String pageId) {
        return Optional.empty();
    }

    @Override
    public boolean addCursorResource(String queryId, CursorResource cursorResource) {
        return false;
    }

    @Override
    public boolean deleteCursorResource(String queryId, String cursorId) {
        return false;
    }

    @Override
    public boolean addPageResource(String queryId, String cursorId, PageResource pageResource) {
        return false;
    }

    @Override
    public boolean deletePageResource(String queryId, String cursorId, String pageId) {
        return false;
    }

    @Override
    public boolean test(CreateQueryRequest.StorageType type) {
        return type.equals(_stored);
    }
}
