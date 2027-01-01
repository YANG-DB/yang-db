package com.yangdb.fuse.core.driver;

import com.yangdb.fuse.dispatcher.provision.PointInTimes;
import com.yangdb.fuse.executor.opensearch.CountingClient;
import com.yangdb.fuse.executor.opensearch.PointInTimeCursorDriver;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.query.entity.EUntyped;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.opensearch.OpenSearchStatusException;
import org.opensearch.action.ActionRequest;
import org.opensearch.action.ActionType;
import org.opensearch.action.admin.indices.get.GetIndexAction;
import org.opensearch.action.admin.indices.get.GetIndexResponse;
import org.opensearch.action.search.SearchRequest;
import org.opensearch.cluster.metadata.AliasMetadata;
import org.opensearch.core.action.ActionListener;
import org.opensearch.core.action.ActionResponse;
import org.opensearch.core.rest.RestStatus;
import org.opensearch.common.unit.TimeValue;

import java.util.Arrays;
import java.util.Collections;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

/** Q151 with Q170: a consistent cursor that goes on keeps its one Point in Time open, and its aliases' filters */
public class StandardCursorDriverResumeTest {
    private static final String CONTEXT = PointInTimes.cursorContext("q", "1");
    private final Cluster cluster = new Cluster();
    private final GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
            Arrays.asList(new GraphVertexSchema.Impl("Flight", new StaticIndexPartitions("open_flights")),
                    new GraphVertexSchema.Impl("Weather", new StaticIndexPartitions("weather"))), Collections.emptyList());
    private int leftoverReleases;
    private final PointInTimes.Handle leftover = new PointInTimes.Handle("pit-1", 60_000, answered -> { }, () -> leftoverReleases++);

    /** its flights are read through an alias that hides some */
    private static class Cluster extends CountingClient {
        private boolean refuseAliases;

        @Override
        @SuppressWarnings("unchecked")
        protected <Q extends ActionRequest, R extends ActionResponse> void doExecute(ActionType<R> action, Q request, ActionListener<R> listener) {
            if (action != GetIndexAction.INSTANCE) {
                super.doExecute(action, request, listener);
                return;
            }
            requests.add(request);
            if (refuseAliases) {
                listener.onFailure(new OpenSearchStatusException("no permissions", RestStatus.FORBIDDEN));
                return;
            }
            AliasMetadata alias = AliasMetadata.builder("open_flights").filter("{\"term\":{\"state\":\"open\"}}").build();
            listener.onResponse((R) new GetIndexResponse(new String[]{"flights", "weather"}, Collections.emptyMap(),
                    Collections.singletonMap("flights", Collections.singletonList(alias)), Collections.emptyMap(),
                    Collections.emptyMap(), Collections.emptyMap(), Collections.emptyMap()));
        }

        private String sent() {
            return requests.stream().map(request -> request.getClass().getSimpleName()).collect(Collectors.toList()).toString();
        }
    }

    /** the query's ttl is so short that every page extends the Point in Time */
    private void resume() {
        PointInTimeCursorDriver.resume(cluster, schema, "q", new Plan(new EntityOp(new AsgEBase<>(new EUntyped(1, "e", 0, 0)))), "pit-1", 2);
    }

    /** this engine task held the cursor before */
    @Before
    public void setUp() {
        PointInTimes.register(CONTEXT, leftover);
    }

    @After
    public void tearDown() {
        PointInTimes.forget(CONTEXT);
    }

    @Test
    public void testResumedCursorExtendsItsSavedPointInTimeAndKeepsTheAliasFilters() {
        resume();
        PointInTimes.Handle resumed = PointInTimes.get(CONTEXT).get();
        assertEquals("pit-1", resumed.getId());
        assertEquals(Collections.singleton("open_flights"), resumed.getAliasQueries().keySet());
        assertEquals("is it open, whose filters; none is opened or deleted", "[SearchRequest, GetIndexRequest]", cluster.sent());
        assertEquals("the handle from before must not delete it", 0, leftoverReleases);

        PointInTimes.extend(CONTEXT);
        assertEquals("[SearchRequest, GetIndexRequest, SearchRequest]", cluster.sent());
        SearchRequest extension = (SearchRequest) cluster.requests.get(2);
        assertEquals("pit-1", extension.source().pointInTimeBuilder().getId());
        assertEquals(TimeValue.timeValueMillis(2), extension.source().pointInTimeBuilder().getKeepAlive());
        assertSame("an extension replaces nothing", resumed, PointInTimes.get(CONTEXT).get());
    }

    @Test
    public void testResumeWhoseAliasesAreRefusedChangesNothingAndCanBeTriedAgain() {
        cluster.refuseAliases = true;
        assertEquals(RestStatus.FORBIDDEN, assertThrows(OpenSearchStatusException.class, this::resume).status());
        assertSame(leftover, PointInTimes.get(CONTEXT).get());
        assertEquals("[SearchRequest, GetIndexRequest]", cluster.sent());
        assertEquals(0, leftoverReleases);

        cluster.refuseAliases = false;
        resume();
        assertEquals(Collections.singleton("open_flights"), PointInTimes.get(CONTEXT).get().getAliasQueries().keySet());
        assertEquals(0, leftoverReleases);
    }
}
