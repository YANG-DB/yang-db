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
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.test.framework.index.ElasticEmbeddedNode;
import com.yangdb.fuse.test.framework.index.GlobalElasticEmbeddedNode;
import com.yangdb.fuse.test.framework.populator.ElasticDataPopulator;
import com.yangdb.fuse.unipop.controller.OpensearchGraphConfiguration;
import com.yangdb.fuse.unipop.controller.common.ElementController;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementPropertySchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import com.yangdb.fuse.unipop.promise.Constraint;
import com.yangdb.fuse.unipop.structure.FuseUniGraph;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.GraphTraversal;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__;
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

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

import static com.yangdb.fuse.model.GlobalConstants.HasKeys.CONSTRAINT;
import static com.yangdb.fuse.test.framework.index.ElasticEmbeddedNode.getClient;

/**
 * KNOWN_ISSUES Q69: a step with no limit of its own reads at most the engine's cap ({@code opensearch.default_search_size},
 * {@value #CAP} here). Its search ended at the cap in silence: a scan of more rows answered exactly the cap, with no
 * {@code truncated} flag (a 10M-row AWS smoke count returned 10,000,000). Now passing the cap follows the cursor's
 * {@code onBreach}: refused ({@code fail}, the default) or the first {@value #CAP} rows, flagged ({@code truncate}).
 */
public class DiscreteScanCapTest {
    private static final int CAP = 1000;
    /** {@code opensearch.max_search_size}: the most rows a LIMIT returns (Q73) */
    private static final int MAX = 1200;
    /** a page boundary falls on the cap, so the exact case needs one more page to see that nothing is left */
    private static final int SCROLL = 250;
    private static final String OVER = "Horse";
    private static final String EXACT = "Dragon";
    private static final String BELOW = "Guild";
    private static final String PREFIX = "q69_scancap_";

    private static FuseUniGraph graph;

    @BeforeClass
    public static void setup() throws Exception {
        GlobalElasticEmbeddedNode.getInstance(DiscreteTraversalTest.CLUSTER_NAME);
        OpensearchGraphConfiguration configuration = new OpensearchGraphConfiguration();
        configuration.setClusterName(DiscreteTraversalTest.CLUSTER_NAME);
        configuration.setElasticGraphScrollSize(SCROLL);
        configuration.setElasticGraphMaxSearchSize(MAX);
        configuration.setElasticGraphDefaultSearchSize(CAP);
        configuration.setElasticGraphScrollTime(600000);

        GraphElementSchemaProvider schemaProvider = new GraphElementSchemaProvider.Impl(
                Arrays.asList(vertex(OVER), vertex(EXACT), vertex(BELOW)), Collections.emptyList());

        UniGraphConfiguration uniGraphConfiguration = new UniGraphConfiguration();
        uniGraphConfiguration.setBulkMax(1000);
        uniGraphConfiguration.setBulkStart(1000);
        MetricRegistry registry = new MetricRegistry();
        Client client = getClient(DiscreteTraversalTest.CLUSTER_NAME, ElasticEmbeddedNode.TRANSPORT_PORT);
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

        populate(client, OVER, CAP + 500);
        populate(client, EXACT, CAP);
        populate(client, BELOW, CAP / 2);
    }

    @Test
    public void testScanBelowTheCapReadsEveryRow() {
        Assert.assertEquals(CAP / 2, count(BELOW));
    }

    @Test
    public void testScanOfExactlyTheCapIsCompleteAndNotFlagged() {
        BudgetScope scope = truncating();
        Assert.assertEquals(CAP, (long) scope.run(() -> count(EXACT)));
        Assert.assertNull(scope.getBreach());
        Assert.assertEquals("no budget: still no refusal", CAP, count(EXACT));
    }

    @Test
    public void testScanPastTheCapWithoutABudgetIsRefused() {
        // before the fix: CAP rows, no error, no flag
        try {
            count(OVER);
            Assert.fail("a scan past the engine's cap must not end in silence");
        } catch (BudgetExceededException e) {
            Assert.assertEquals(BudgetBreach.SCAN_LIMIT, e.getBreach().getBudget());
            Assert.assertEquals(CAP, e.getBreach().getLimit());
            Assert.assertEquals("the hop is the step's pattern tag", OVER, e.getBreach().getHop());
            Assert.assertTrue(e.getMessage(), e.getMessage().startsWith(
                    "scan limit reached: more than opensearch.default_search_size=" + CAP + " rows read under '" + OVER + "'"));
        }
    }

    @Test
    public void testScanPastTheCapUnderAFailingBudgetIsRefused() {
        BudgetScope scope = new BudgetScope(new TraversalBudget(null, null, null, null, TraversalBudget.OnBreach.fail));
        try {
            scope.run(() -> count(OVER));
            Assert.fail("onBreach fail must refuse a scan past the engine's cap");
        } catch (BudgetExceededException e) {
            Assert.assertEquals(BudgetBreach.SCAN_LIMIT, e.getBreach().getBudget());
        }
    }

    @Test
    public void testScanPastTheCapUnderATruncatingBudgetIsTheCapFlagged() {
        BudgetScope scope = truncating();
        Assert.assertEquals(CAP, (long) scope.run(() -> count(OVER)));
        Assert.assertEquals(BudgetBreach.SCAN_LIMIT, scope.getBreach().getBudget());
        Assert.assertEquals(CAP, scope.getBreach().getLimit());
    }

    @Test
    public void testALimitAboveTheMaximumReturnsTheMaximumFlaggedWhateverOnBreachSays() {
        // Q73, before the fix: MAX rows, no flag
        for (TraversalBudget.OnBreach onBreach : TraversalBudget.OnBreach.values()) {
            BudgetScope scope = new BudgetScope(new TraversalBudget(null, null, null, null, onBreach));
            Assert.assertEquals(MAX, (long) scope.run(() -> count(OVER, MAX + 100)));
            Assert.assertEquals(BudgetBreach.LIMIT_CAP, scope.getFlagged().getBudget());
            Assert.assertEquals(MAX, scope.getFlagged().getLimit());
            Assert.assertEquals(OVER, scope.getFlagged().getHop());
        }
        Assert.assertEquals("outside a page call there is nothing to flag", MAX, count(OVER, MAX + 100));
    }

    @Test
    public void testALimitThatLeavesNoRowOutByTheMaximumIsNotFlagged() {
        BudgetScope scope = truncating();
        Assert.assertEquals("a LIMIT of the maximum", MAX, (long) scope.run(() -> count(OVER, MAX)));
        Assert.assertEquals("a LIMIT between the scan cap and the maximum", CAP + 100, (long) scope.run(() -> count(OVER, CAP + 100)));
        Assert.assertEquals("fewer rows than the maximum", CAP, (long) scope.run(() -> count(EXACT, MAX + 100)));
        Assert.assertNull(scope.getFlagged());
    }

    private static BudgetScope truncating() {
        return new BudgetScope(new TraversalBudget(null, null, null, null, TraversalBudget.OnBreach.truncate));
    }

    private static long count(String label) {
        return count(label, -1);
    }

    private static long count(String label, long limit) {
        GraphTraversal<Vertex, Vertex> scan = graph.traversal().V().has(CONSTRAINT, Constraint.by(__.has(T.label, label)));
        scan = (limit < 0 ? scan : scan.limit(limit)).as(label);
        long read = 0;
        while (scan.hasNext()) {
            scan.next();
            read++;
        }
        return read;
    }

    private static GraphVertexSchema vertex(String label) {
        return new GraphVertexSchema.Impl(label, new StaticIndexPartitions(PREFIX + label.toLowerCase()),
                Collections.singletonList(new GraphElementPropertySchema.Impl("name", "string")));
    }

    private static void populate(Client client, String label, int rows) throws Exception {
        String index = PREFIX + label.toLowerCase();
        if (client.admin().indices().prepareExists(index).get().isExists()) {
            client.admin().indices().prepareDelete(index).get();
        }
        client.admin().indices().prepareCreate(index)
                .setSettings(Settings.builder().put("number_of_shards", 1).put("number_of_replicas", 0).build())
                .setMapping("type", "type=keyword")
                .get();
        new ElasticDataPopulator(client, index, "pge", "id", () -> () -> new Iterator<Map<String, Object>>() {
            private int i = 0;

            @Override
            public boolean hasNext() {
                return i < rows;
            }

            @Override
            public Map<String, Object> next() {
                Map<String, Object> row = new HashMap<>();
                row.put("id", label + i);
                row.put("type", label);
                row.put("name", label + " number " + i);
                i++;
                return row;
            }
        }).populate();
        client.admin().indices().refresh(new RefreshRequest(index)).actionGet();
    }
}
