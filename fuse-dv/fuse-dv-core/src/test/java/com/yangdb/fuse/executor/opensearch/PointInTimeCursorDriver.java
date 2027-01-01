package com.yangdb.fuse.executor.opensearch;

import com.codahale.metrics.MetricRegistry;
import com.yangdb.fuse.core.driver.StandardCursorDriver;
import com.yangdb.fuse.dispatcher.cursor.Cursor;
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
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
        ResourceStore store = Mockito.mock(ResourceStore.class);
        when(store.holdsCursor(any(), any())).thenReturn(true);
        CreatePathsCursorRequest request = new CreatePathsCursorRequest();
        request.setConsistent(true);
        new PointInTimeCursorDriver(client, store, schema).createResource(new QueryResource(null, null,
                AsgQuery.Builder.start("q", "o").build(), new QueryMetadata(CreateQueryRequestMetadata.StorageType._volatile,
                queryId, "q", false, 1L, 60_000), new PlanWithCost<>(plan, null)), "1", request);
    }
}
