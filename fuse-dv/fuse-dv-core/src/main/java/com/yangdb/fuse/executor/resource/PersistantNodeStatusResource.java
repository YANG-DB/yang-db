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

import com.codahale.metrics.Gauge;
import com.codahale.metrics.MetricRegistry;
import com.google.inject.Inject;
import com.google.inject.name.Named;
import com.yangdb.fuse.dispatcher.metrics.FuseMetrics;
import com.yangdb.fuse.dispatcher.resource.store.NodeStatusResource;
import com.yangdb.fuse.dispatcher.resource.store.SystemResourceKind;
import org.opensearch.action.admin.indices.create.CreateIndexRequest;
import org.opensearch.action.get.GetResponse;
import org.opensearch.action.index.IndexResponse;
import org.opensearch.action.support.ActiveShardCount;
import org.opensearch.transport.client.Client;
import org.opensearch.index.IndexNotFoundException;
import org.opensearch.core.rest.RestStatus;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.yangdb.fuse.executor.ExecutorModule.globalClient;

public class PersistantNodeStatusResource implements NodeStatusResource {

    public static final String SYSTEM = "fuse_node_info";
    public static final String ID = "id";
    public static final String DATA = "data";
    public static final String UPDATE_TIME = "updateTime";
    /** the load gauges of {@code /fuse/metrics} ({@link FuseMetrics#loadReport()}), as one object */
    public static final String LOAD = "load";
    /**
     * the former mapping type of the node status documents; OpenSearch 2.x has no types, the documents carry
     * {@link SystemResourceKind#FIELD} = {@link SystemResourceKind#NODE} instead
     */
    public static final String RESOURCE = "resource";

    public static final String nodeName = "PersistantNodeStatusResource.@nodeName";

    private String name;
    private Client client;
    private MetricRegistry registry;

    @Inject
    public PersistantNodeStatusResource(@Named(globalClient) Client client,
                                        MetricRegistry registry) throws UnknownHostException {

        this.name = InetAddress.getLocalHost().getHostAddress();
        this.client = client;
        this.registry = registry;
    }


    @Override
    public Map<String, Object> getMetrics() {
        return getMetrics(name);
    }

    @Override
    public Map<String, Object> getMetrics(String node) {
        try {
            final GetResponse response = client.prepareGet(SYSTEM, node).get();
            if (response.isExists() && SystemResourceKind.matches(response.getSource(), SystemResourceKind.NODE))
                return Collections.emptyMap();
        } catch (IndexNotFoundException e) {
            createIndex();
        }
        return Collections.emptyMap();
    }

    @Override
    public boolean report() {
        try {
            IndexResponse response = client.prepareIndex(SYSTEM).setId(name).setSource(document()).execute().actionGet();
            return response.status() == RestStatus.CREATED || response.status() == RestStatus.OK;
        } catch (IndexNotFoundException e) {
            createIndex();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return false;
    }

    private void createIndex() {
        client.admin().indices()
                .create(new CreateIndexRequest()
                        .waitForActiveShards(ActiveShardCount.ALL)
                        .index(SYSTEM)
                        .mapping(mapping())).actionGet();
    }

    /**
     * the system mapping, except {@link #DATA}: here it is an object (kept in the source only), not the JSON string
     * the stored queries write
     */
    private static Map<String, Object> mapping() {
        Map<String, Object> mapping = SystemResourceKind.mapping();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("type", "object");
        data.put("enabled", false);
        ((Map<String, Object>) mapping.get("properties")).put(DATA, data);
        return mapping;
    }

    /** the heartbeat document */
    Map<String, Object> document() {
        Map<String, Object> document = new LinkedHashMap<>();
        document.put(SystemResourceKind.FIELD, SystemResourceKind.NODE);
        document.put(NODE, name);
        document.put(UPDATE_TIME, System.currentTimeMillis());
        document.put(DATA, logStatus());
        document.put(LOAD, FuseMetrics.loadReport());
        return document;
    }

    private Map<String, Object> logStatus() {
        Map<String, Object> stats = new HashMap<>();
        registry.getMetrics().forEach((key, value) -> {
            switch (key) {
                case "memory.total.used" :
                    stats.put(key, ((Gauge) value).getValue());
                    break;
                case "memory.heap.usage" :
                    stats.put(key, ((Gauge) value).getValue());
                    break;
                case "threads.count" :
                    stats.put(key, ((Gauge) value).getValue());
                    break;
            }
        });
        return stats;
    }

}
