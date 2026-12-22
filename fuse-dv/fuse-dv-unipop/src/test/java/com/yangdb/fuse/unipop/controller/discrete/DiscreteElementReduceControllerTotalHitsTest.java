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
import com.yangdb.fuse.unipop.promise.Constraint;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementPropertySchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import com.yangdb.fuse.unipop.structure.FuseUniGraph;
import org.apache.tinkerpop.gremlin.process.traversal.P;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.structure.T;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import org.opensearch.action.admin.indices.refresh.RefreshRequest;
import org.opensearch.common.settings.Settings;
import org.opensearch.transport.client.Client;
import org.unipop.configuration.UniGraphConfiguration;
import org.unipop.process.strategyregistrar.StandardStrategyProvider;
import org.unipop.query.controller.ControllerManager;
import org.unipop.query.controller.UniQueryController;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

import static com.yangdb.fuse.model.GlobalConstants.HasKeys.CONSTRAINT;
import static com.yangdb.fuse.test.framework.index.ElasticEmbeddedNode.getClient;

/**
 * The planner costs a start by counting it ({@code traversal.count()}, {@code CountCostEstimator}), which reaches
 * {@link DiscreteElementReduceController#count}: a search's hit total. OpenSearch counts hits exactly only up to
 * 10,000 unless the search asks for {@code track_total_hits}; above that the count came back as 10,000.
 */
public class DiscreteElementReduceControllerTotalHitsTest {
    private static final int ROWS = 12_000;
    private static final String INDEX = "count_cap_horse";

    private static Client client;
    private static FuseUniGraph graph;

    @BeforeClass
    public static void setup() throws Exception {
        GlobalElasticEmbeddedNode.getInstance(DiscreteTraversalTest.CLUSTER_NAME);
        OpensearchGraphConfiguration configuration = new OpensearchGraphConfiguration();
        configuration.setClusterName(DiscreteTraversalTest.CLUSTER_NAME);
        configuration.setElasticGraphScrollSize(1000);
        configuration.setElasticGraphMaxSearchSize(1_000_000_000L);
        configuration.setElasticGraphDefaultSearchSize(10_000_000L);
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
                return ImmutableSet.of(new DiscreteElementReduceController(client, configuration, uniGraph,
                        schemaProvider, registry));
            }

            @Override
            public void close() {
            }
        }, new StandardStrategyProvider());

        if (client.admin().indices().prepareExists(INDEX).get().isExists()) {
            client.admin().indices().prepareDelete(INDEX).get();
        }
        client.admin().indices().prepareCreate(INDEX)
                .setSettings(Settings.builder().put("number_of_shards", 1).put("number_of_replicas", 0).build())
                .setMapping("type", "type=keyword", "distance", "type=integer")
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
                horse.put("distance", i);
                i++;
                return horse;
            }
        }).populate();
        client.admin().indices().refresh(new RefreshRequest(INDEX)).actionGet();
    }

    @AfterClass
    public static void cleanup() {
        client.admin().indices().prepareDelete(INDEX).get();
    }

    @Test
    public void testCountOfMoreThan10000VerticesIsExact() {
        long count = graph.traversal().V().has(CONSTRAINT, Constraint.by(__.has(T.label, "Horse"))).count().next();
        Assert.assertEquals(ROWS, count);
    }

    @Test
    public void testCountOfMoreThan10000VerticesWithConditionIsExact() {
        long count = graph.traversal().V().has(CONSTRAINT, Constraint.by(__.and(__.has(T.label, "Horse"),
                __.has("distance", P.lt(11_000))))).count().next();
        Assert.assertEquals(11_000, count);
    }
}
