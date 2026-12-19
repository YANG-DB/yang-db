package com.yangdb.fuse.unipop.controller.discrete;

/*-
 * #%L
 * fuse-dv-unipop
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

import com.codahale.metrics.MetricRegistry;
import com.google.common.collect.ImmutableSet;
import com.yangdb.fuse.test.framework.index.ElasticEmbeddedNode;
import com.yangdb.fuse.test.framework.index.GlobalElasticEmbeddedNode;
import com.yangdb.fuse.test.framework.populator.ElasticDataPopulator;
import com.yangdb.fuse.unipop.controller.OpensearchGraphConfiguration;
import com.yangdb.fuse.unipop.controller.common.ElementController;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementPropertySchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import com.yangdb.fuse.unipop.structure.FuseUniGraph;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.GraphTraversal;
import org.apache.tinkerpop.gremlin.structure.T;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import org.opensearch.action.admin.indices.refresh.RefreshRequest;
import org.opensearch.common.settings.Settings;
import org.opensearch.transport.client.Client;
import org.unipop.configuration.UniGraphConfiguration;
import org.unipop.query.controller.ControllerManager;
import org.unipop.query.controller.UniQueryController;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

import static com.yangdb.fuse.test.framework.index.ElasticEmbeddedNode.getClient;

/**
 * KNOWN_ISSUES Q61: reading a large result must not keep the rows already read. A search's hits were wrapped in a
 * javaslang {@code Stream} whose {@code flatMap} keeps the head of its source, so every hit read stayed in memory until
 * the whole search was read: 2,000,000 rows filled a 2 GB engine heap, however small its pages. Here a scan of
 * {@value #ROWS} vertices is read to its end and the live heap, after a full GC, must not grow with the rows read.
 */
public class DiscreteLargeScanMemoryTest {
    private static final int ROWS = 150_000;
    private static final String INDEX = "q61_heapscan_horse";
    /** before the fix the scan kept about 0.6 KB per row read: about 75 MB between the two measurements */
    private static final long MAX_GROWTH_MB = 25;

    private static Client client;
    private static FuseUniGraph graph;

    @BeforeClass
    public static void setup() throws Exception {
        GlobalElasticEmbeddedNode.getInstance(DiscreteTraversalTest.CLUSTER_NAME);
        OpensearchGraphConfiguration configuration = new OpensearchGraphConfiguration();
        configuration.setClusterName(DiscreteTraversalTest.CLUSTER_NAME);
        configuration.setElasticGraphScrollSize(1000);
        configuration.setElasticGraphMaxSearchSize(1_000_000_000L);
        configuration.setElasticGraphDefaultSearchSize(1_000_000_000L);
        configuration.setElasticGraphScrollTime(600000);

        GraphElementSchemaProvider schemaProvider = new GraphElementSchemaProvider.Impl(
                Collections.singletonList(new GraphVertexSchema.Impl("Horse", new StaticIndexPartitions(INDEX),
                        Arrays.asList(new GraphElementPropertySchema.Impl("name", "string"),
                                new GraphElementPropertySchema.Impl("distance", "int")))),
                Collections.emptyList());

        UniGraphConfiguration uniGraphConfiguration = new UniGraphConfiguration();
        uniGraphConfiguration.setBulkMax(1000);
        uniGraphConfiguration.setBulkStart(1000);
        MetricRegistry registry = new MetricRegistry();
        client = getClient(DiscreteTraversalTest.CLUSTER_NAME, ElasticEmbeddedNode.TRANSPORT_PORT);
        graph = new FuseUniGraph(uniGraphConfiguration, uniGraph -> new ControllerManager() {
            @Override
            public Set<UniQueryController> getControllers() {
                return ImmutableSet.of(new ElementController(new DiscreteElementVertexController(client, configuration,
                        uniGraph, schemaProvider, DiscreteTraversalTest.orderProvider, registry), null));
            }

            @Override
            public void close() {
            }
        }, new DiscreteTraversalTest.NewStandardStrategyProvider());

        if (client.admin().indices().prepareExists(INDEX).get().isExists()) {
            client.admin().indices().prepareDelete(INDEX).get();
        }
        client.admin().indices().prepareCreate(INDEX)
                .setSettings(Settings.builder().put("number_of_shards", 1).put("number_of_replicas", 0).build())
                .setMapping("type", "type=keyword")
                .get();
        new ElasticDataPopulator(client, INDEX, "pge", "id", () -> () -> new Iterator<Map<String, Object>>() {
            private int i = 0;

            @Override
            public boolean hasNext() {
                return i < ROWS;
            }

            @Override
            public Map<String, Object> next() {
                Map<String, Object> horse = new HashMap<>();
                horse.put("id", "h" + i);
                horse.put("type", "Horse");
                horse.put("name", "horse number " + i);
                horse.put("distance", i % 1000);
                i++;
                return horse;
            }
        }).populate();
        client.admin().indices().refresh(new RefreshRequest(INDEX)).actionGet();
    }

    @Test
    public void testScanOfManyVerticesKeepsNoReadRowsInMemory() {
        GraphTraversal<Vertex, Vertex> scan = graph.traversal().V().has(T.label, "Horse");
        long read = 0;
        long afterFirstRows = -1;
        long beforeEnd = -1;
        while (scan.hasNext()) {
            scan.next();
            read++;
            if (read == 20_000) {
                afterFirstRows = liveHeapMb();
            } else if (read == ROWS - 10_000) {
                beforeEnd = liveHeapMb();
            }
        }
        Assert.assertEquals(ROWS, read);
        long growth = beforeEnd - afterFirstRows;
        Assert.assertTrue("live heap grew " + growth + " MB while " + (ROWS - 30_000)
                + " more rows were read: the scan keeps the rows it already returned", growth < MAX_GROWTH_MB);
    }

    private static long liveHeapMb() {
        for (int i = 0; i < 3; i++) {
            System.gc();
        }
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed() / (1024 * 1024);
    }
}
