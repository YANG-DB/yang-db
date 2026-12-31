package com.yangdb.fuse.dispatcher.driver;

import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.InMemoryResourceStore;
import com.yangdb.fuse.dispatcher.resource.store.ResourceOwner;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.model.asgQuery.AsgCompositeQuery;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgShortestPath;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import com.yangdb.fuse.model.query.properties.constraint.ConstraintOp;
import com.yangdb.fuse.model.query.quant.QuantType;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.resourceInfo.QueryResourceInfo;
import com.yangdb.fuse.model.transport.CreateJsonQueryRequest;
import com.yangdb.fuse.model.transport.CreateQueryRequest;
import com.yangdb.fuse.model.transport.ExecuteStoredQueryRequest;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreatePathsCursorRequest;
import com.yangdb.fuse.model.validation.ValidationResult;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.MDC;

import java.util.Collections;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.*;
import static org.junit.Assert.*;

/**
 * KNOWN_ISSUES Q120: with authentication on, a new query can't take the id of a query another caller created: it is
 * refused with a {@link FuseError.Conflict} and the other caller's query stays. A caller's own id can be used again, and
 * nothing changes when the caller or the owner is not known (authentication off).
 */
public class QueryDriverBaseQueryIdOwnerTest {
    private InMemoryResourceStore store;
    private QueryDriverBase driver;
    /** what the stubbed Cypher translator returns */
    private AsgQuery translated;

    @Before
    public void setUp() {
        store = new InMemoryResourceStore();
        translated = plain("q");
        driver = new QueryDriverBase(null, null, query -> plain(query.getName()), type -> query -> translated,
                asg -> ValidationResult.OK, store, new DefaultAppUrlSupplier("/fuse")) {
            @Override
            protected QueryResource createResource(CreateQueryRequest request, Query query, AsgQuery asgQuery, QueryMetadata metadata) {
                return new QueryResource(request, query, asgQuery, metadata, null);
            }

            @Override
            protected PlanWithCost<Plan, PlanDetailedCost> planWithCost(QueryMetadata metadata, AsgQuery query) {
                return null;
            }

            @Override
            protected AsgQuery rewrite(AsgQuery asgQuery) {
                return asgQuery;
            }
        };
    }

    @After
    public void signOut() {
        MDC.remove(ResourceOwner.MDC_KEY);
    }

    private static void signIn(String caller) {
        MDC.put(ResourceOwner.MDC_KEY, caller);
    }

    private static AsgQuery plain(String name) {
        return start(name, "Dragons").next(typed(1, "Person", "a")).build();
    }

    private static Query v1() {
        return Query.Builder.instance().withName("v1").withOnt("Dragons").build();
    }

    private QueryResourceInfo cypher(String id) {
        return driver.create(new CreateJsonQueryRequest(id, id, "cypher", "MATCH ...", "Dragons", (CreateCursorRequest) null)).get();
    }

    private static void assertConflict(QueryResourceInfo info) {
        assertTrue("409: " + info.getError(), info.getError() instanceof FuseError.Conflict);
    }

    @Test
    public void testCypherQueryCannotReplaceAnotherCallersQuery() {
        signIn("alice");
        assertNull(cypher("q").getError());
        QueryResource hers = store.getQueryResource("q").get();

        signIn("bob");
        assertConflict(cypher("q"));
        assertSame(hers, store.getQueryResource("q").get());
    }

    @Test
    public void testV1QueryCannotReplaceAnotherCallersQuery() {
        signIn("alice");
        assertNull(driver.create(new CreateQueryRequest("q", "q", v1())).get().getError());
        QueryResource hers = store.getQueryResource("q").get();

        signIn("bob");
        assertConflict(driver.create(new CreateQueryRequest("q", "q", v1())).get());
        assertSame(hers, store.getQueryResource("q").get());
    }

    @Test
    public void testStoredQueryCallCannotReplaceAnotherCallersQuery() {
        signIn("alice");
        assertNull(cypher("q").getError());
        QueryResource hers = store.getQueryResource("q").get();

        signIn("bob");
        assertNull(cypher("template").getError());
        assertConflict(driver.call(new ExecuteStoredQueryRequest("q", "template", new CreatePathsCursorRequest(),
                Collections.emptyList(), Collections.emptyList())).get());
        assertSame(hers, store.getQueryResource("q").get());
    }

    @Test
    public void testCallerReusesTheirOwnId() {
        signIn("alice");
        assertNull(cypher("q").getError());
        QueryResource first = store.getQueryResource("q").get();
        assertNull(cypher("q").getError());
        assertNotSame(first, store.getQueryResource("q").get());
    }

    @Test
    public void testDeletedQuerysIdIsFree() {
        signIn("alice");
        cypher("q");
        store.deleteQueryResource("q");
        signIn("bob");
        assertNull(cypher("q").getError());
    }

    @Test
    public void testIdIsReusedWhenAuthenticationIsOffOrTheOwnerIsNotKnown() {
        assertNull(cypher("q").getError());
        assertNull("authentication off", cypher("q").getError());
        signIn("alice");
        assertNull("a query without an owner", cypher("q").getError());
        signOut();
        assertNull("authentication off again", cypher("q").getError());
    }

    /** an inner query is stored as {@code <id>-><its name>}, an id another caller may have taken */
    @Test
    public void testInnerQueryCannotReplaceAnotherCallersQuery() {
        signIn("alice");
        assertNull(cypher("q->inner").getError());
        QueryResource hers = store.getQueryResource("q->inner").get();

        signIn("bob");
        AsgQuery inner = plain("inner");
        inner.setOrigin(v1());
        translated = new AsgCompositeQuery(plain("q")).with(inner);
        assertConflict(cypher("q"));
        assertSame(hers, store.getQueryResource("q->inner").get());
        assertFalse(store.getQueryResource("q").isPresent());
    }

    /** a shortestPath() probe is stored as {@code <id>_shortestPath_<k>} and deleted after it ran */
    @Test
    public void testShortestPathProbeCannotReplaceOrDeleteAnotherCallersQuery() {
        signIn("alice");
        assertNull(cypher("q_shortestPath_1").getError());
        QueryResource hers = store.getQueryResource("q_shortestPath_1").get();

        signIn("bob");
        translated = start("q", "Dragons")
                .next(typed(1, "Person", "a"))
                .next(quant1(100, QuantType.all))
                .in(eProp(101, "name", Constraint.of(ConstraintOp.eq, "x")), rel(2, "Know", Rel.Direction.RL, "Rel_#2")
                        .next(typed(3, "Person", "b")))
                .build();
        translated.setShortestPath(new AsgShortestPath(2, 3));
        assertConflict(cypher("q"));
        assertSame(hers, store.getQueryResource("q_shortestPath_1").get());
    }
}
