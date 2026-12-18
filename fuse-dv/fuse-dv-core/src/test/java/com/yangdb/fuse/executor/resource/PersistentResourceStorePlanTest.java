package com.yangdb.fuse.executor.resource;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.costs.DoubleCost;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.execution.plan.entity.EntityFilterOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityJoinOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationFilterOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.transport.CreateQueryRequest;
import com.yangdb.fuse.model.transport.CreateQueryRequestMetadata.StorageType;
import org.junit.Assert;
import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.concrete;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.ePropGroup;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.rel;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.relProp;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.typed;

/**
 * F35.3b: the query document carries the chosen plan in the form of {@code PlanCodec}, and a query read back from it
 * gets its plan, on the nodes of the ASG read back with it. No OpenSearch here: the document is the map the store
 * writes, and the store's client is never reached ({@code PersistentResourceStoreIT} covers the index itself).
 */
public class PersistentResourceStorePlanTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final PersistentResourceStore store = new PersistentResourceStore(() -> null, mapper, Collections.emptySet());

    /** Start[0]:EConcrete[1]:EPropGroup[101]:Rel[2]:RelPropGroup[201]:ETyped[3] */
    static AsgQuery asg() {
        return AsgQuery.Builder.start("Q1", "Dragons")
                .next(concrete(1, "p1", "Person", "entity1", "A"))
                .next(ePropGroup(101))
                .next(rel(2, "own", Rel.Direction.R).below(relProp(201)))
                .next(typed(3, "Dragon", "B"))
                .build();
    }

    static PlanWithCost<Plan, PlanDetailedCost> plan(AsgQuery asg) {
        return new PlanWithCost<>(new Plan(new EntityOp(AsgQueryUtil.element$(asg, 1)),
                new EntityFilterOp(AsgQueryUtil.element$(asg, 101)),
                new RelationOp(AsgQueryUtil.element$(asg, 2)),
                new RelationFilterOp(AsgQueryUtil.element$(asg, 201)),
                new EntityOp(AsgQueryUtil.element$(asg, 3))),
                new PlanDetailedCost(new DoubleCost(3.0), Collections.emptyList()));
    }

    static QueryResource query(String id, AsgQuery asg, PlanWithCost<Plan, PlanDetailedCost> plan) {
        Query query = Query.Builder.instance().withName(id).withOnt("Dragons").build();
        return new QueryResource(new CreateQueryRequest(id, id, query), query, asg,
                new QueryMetadata(StorageType._volatile, id, id, false, System.currentTimeMillis(), 100000L), plan);
    }

    /** the query document's fields, as {@code addQueryResource} writes them */
    private Map<String, Object> document(QueryResource resource) throws Exception {
        Map<String, Object> doc = new HashMap<>();
        doc.put(PersistentResourceStore.NAME, resource.getQueryMetadata().getName());
        doc.put(PersistentResourceStore.TTL, resource.getQueryMetadata().getTtl());
        doc.put(PersistentResourceStore.CREATION_TIME, resource.getQueryMetadata().getCreationTime());
        doc.put(PersistentResourceStore.REQUEST, mapper.writeValueAsString(resource.getRequest()));
        doc.put(PersistentResourceStore.QUERY, mapper.writeValueAsString(resource.getQuery()));
        doc.put(PersistentResourceStore.ASG, mapper.writeValueAsString(resource.getAsgQuery()));
        doc.put(PersistentResourceStore.STORAGE_TYPE, String.valueOf(resource.getQueryMetadata().getStorageType()));
        doc.put(PersistentResourceStore.PLAN, store.planJson(resource));
        doc.put(PersistentResourceStore.MAX_ROWS, resource.getMaxRows());
        return doc;
    }

    @Test
    public void testQueryReadBackGetsItsPlanOnTheAsgReadBack() throws Exception {
        AsgQuery asg = asg();
        QueryResource saved = query("p1", asg, plan(asg)).withMaxRows(1);
        QueryResource restored = store.buildQueryResource("p1", document(saved));
        Assert.assertTrue(restored.isRestored());
        Assert.assertTrue(restored.hasExecutionPlan());
        Assert.assertEquals(saved.getExecutionPlan().getPlan().toString(), restored.getExecutionPlan().getPlan().toString());
        Assert.assertEquals(new DoubleCost(3.0), restored.getExecutionPlan().getCost().getGlobalCost());
        //each op wraps the node of the ASG read back, not a copy
        for (int i = 0; i < 5; i++) {
            AsgEBase<?> node = ((com.yangdb.fuse.model.execution.plan.AsgEBasePlanOp<?>) restored.getExecutionPlan().getPlan().getOps().get(i)).getAsgEbase();
            Assert.assertSame(AsgQueryUtil.element$(restored.getAsgQuery(), node.geteNum()), node);
        }
        //and the ASG read back has its parent links again
        Assert.assertSame(AsgQueryUtil.element$(restored.getAsgQuery(), 2),
                AsgQueryUtil.element$(restored.getAsgQuery(), 201).getParents().get(0));
        //F2.1: a shortestPath query's one-row cap comes back with it
        Assert.assertEquals(1, restored.getMaxRows());
    }

    @Test
    public void testQueryWithoutACapReadsBackWithoutOne() throws Exception {
        AsgQuery asg = asg();
        Assert.assertEquals(-1, store.buildQueryResource("p2", document(query("p2", asg, plan(asg)))).getMaxRows());
    }

    @Test
    public void testPlanSavedBeforeF35_3bIsNotReadAndTheQueryHasNoPlan() throws Exception {
        AsgQuery asg = asg();
        QueryResource saved = query("old", asg, plan(asg));
        Map<String, Object> doc = document(saved);
        //F35.1 wrote the plan with Jackson as it was: no version
        doc.put(PersistentResourceStore.PLAN, mapper.writeValueAsString(saved.getExecutionPlan()));
        doc.remove(PersistentResourceStore.MAX_ROWS);
        QueryResource restored = store.buildQueryResource("old", doc);
        Assert.assertTrue(restored.isRestored());
        Assert.assertFalse(restored.hasExecutionPlan());
        Assert.assertSame(PlanWithCost.EMPTY_PLAN, restored.getExecutionPlan());
    }

    @Test
    public void testQueryWithoutAPlanFieldReadsBackWithoutAPlan() throws Exception {
        AsgQuery asg = asg();
        Map<String, Object> doc = document(query("none", asg, PlanWithCost.EMPTY_PLAN));
        Assert.assertNull(doc.get(PersistentResourceStore.PLAN));
        Assert.assertFalse(store.buildQueryResource("none", doc).hasExecutionPlan());
    }

    @Test
    public void testPlanIsSavedInTheCodecForm() {
        AsgQuery asg = asg();
        String json = store.planJson(query("p3", asg, plan(asg)));
        Assert.assertTrue(json, json.startsWith("{\"version\":2,"));
    }

    @Test
    public void testPlanWithAJoinIsNotSaved() {
        AsgQuery asg = asg();
        Plan left = new Plan(new EntityOp(AsgQueryUtil.element$(asg, 1)), new RelationOp(AsgQueryUtil.element$(asg, 2)),
                new EntityOp(AsgQueryUtil.element$(asg, 3)));
        Plan right = new Plan(new EntityOp(AsgQueryUtil.element$(asg, 3)));
        Assert.assertNull(store.planJson(query("j", asg,
                new PlanWithCost<>(new Plan(new EntityJoinOp(left, right)), new PlanDetailedCost()))));
    }

    @Test
    public void testPlanOfAQueryWithInnerQueriesIsNotSaved() {
        AsgQuery asg = asg();
        QueryResource outer = query("outer", asg, plan(asg));
        outer.addInnerQueryResource(query("outer->inner", asg(), plan(asg())));
        Assert.assertNull(store.planJson(outer));
    }

    @Test
    public void testEmptyPlanIsNotSaved() {
        Assert.assertNull(store.planJson(query("e", asg(), PlanWithCost.EMPTY_PLAN)));
        Assert.assertNull(store.planJson(query("n", asg(), null)));
    }
}
