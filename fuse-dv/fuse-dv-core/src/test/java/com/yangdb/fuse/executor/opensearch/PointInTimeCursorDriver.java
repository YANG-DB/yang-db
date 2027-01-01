package com.yangdb.fuse.executor.opensearch;

import com.codahale.metrics.MetricRegistry;
import com.yangdb.fuse.core.driver.StandardCursorDriver;
import com.yangdb.fuse.dispatcher.cursor.Cursor;
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.dispatcher.resource.CursorPosition;
import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.ResourceStore;
import com.yangdb.fuse.executor.ontology.UniGraphProvider;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.transport.CreateQueryRequestMetadata;
import com.yangdb.fuse.model.transport.cursor.CreatePathsCursorRequest;
import com.yangdb.fuse.unipop.process.traversal.dsl.graph.__;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import org.mockito.Mockito;
import org.opensearch.transport.client.Client;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** opens the Point in Time of a consistent cursor as the engine does; the cursor itself reads nothing */
public final class PointInTimeCursorDriver extends StandardCursorDriver {
    private PointInTimeCursorDriver(Client client, ResourceStore store, GraphElementSchemaProvider schema) {
        super(client, store, null, ontologies(), ontology -> schema, (plan, context) -> __.start(),
                context -> Mockito.mock(Cursor.class), Mockito.mock(UniGraphProvider.class, Mockito.RETURNS_DEEP_STUBS), null, new MetricRegistry());
    }

    private static OntologyProvider ontologies() {
        OntologyProvider ontologies = Mockito.mock(OntologyProvider.class);
        when(ontologies.get(any())).thenReturn(Optional.of(new Ontology()));
        return ontologies;
    }

    /** for the cursor "1" of this query; released with {@code PointInTimes.releaseQuery} */
    public static void open(Client client, GraphElementSchemaProvider schema, String queryId, Plan plan) {
        driver(client, schema).createResource(query(queryId, plan, 60_000), "1", request());
    }

    /** the same cursor, going on in another engine task that has its document only */
    public static void resume(Client client, GraphElementSchemaProvider schema, String queryId, Plan plan, String pointInTime) {
        resume(client, schema, queryId, plan, pointInTime, 60_000);
    }

    /** @param ttl the query's; the Point in Time of one of 2 ms is extended by every page */
    public static void resume(Client client, GraphElementSchemaProvider schema, String queryId, Plan plan, String pointInTime, long ttl) {
        driver(client, schema).resume(query(queryId, plan, ttl), new CursorResource("1", null, null, request())
                .withPosition(CursorPosition.start(pointInTime, 1L)));
    }

    private static PointInTimeCursorDriver driver(Client client, GraphElementSchemaProvider schema) {
        ResourceStore store = Mockito.mock(ResourceStore.class);
        when(store.holdsCursor(any(), any())).thenReturn(true);
        return new PointInTimeCursorDriver(client, store, schema);
    }

    private static CreatePathsCursorRequest request() {
        CreatePathsCursorRequest request = new CreatePathsCursorRequest();
        request.setConsistent(true);
        return request;
    }

    private static QueryResource query(String queryId, Plan plan, long ttl) {
        return new QueryResource(null, null, AsgQuery.Builder.start("q", "o").build(),
                new QueryMetadata(CreateQueryRequestMetadata.StorageType._volatile, queryId, "q", false, 1L, ttl), new PlanWithCost<>(plan, null));
    }
}
