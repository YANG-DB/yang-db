package com.yangdb.fuse.unipop.controller.common.appender;

import com.yangdb.fuse.unipop.controller.common.context.ElementControllerContext;
import com.yangdb.fuse.unipop.controller.common.context.VertexControllerContext;
import com.yangdb.fuse.unipop.controller.promise.appender.FilterIndexSearchAppender;
import com.yangdb.fuse.unipop.controller.search.SearchBuilder;
import com.yangdb.fuse.unipop.promise.IdPromise;
import com.yangdb.fuse.unipop.promise.TraversalConstraint;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.NestedIndexPartitions;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import com.yangdb.fuse.unipop.structure.ElementType;
import com.yangdb.fuse.unipop.structure.promise.PromiseVertex;
import javaslang.collection.Stream;
import org.apache.tinkerpop.gremlin.process.traversal.P;
import org.apache.tinkerpop.gremlin.process.traversal.Step;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.structure.T;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.junit.Test;
import org.opensearch.action.search.SearchAction;
import org.opensearch.action.search.SearchRequest;
import org.opensearch.action.search.SearchRequestBuilder;
import org.opensearch.transport.client.Client;
import org.unipop.query.StepDescriptor;

import java.util.Arrays;
import java.util.Collections;
import java.util.Optional;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * KNOWN_ISSUES Q87: a nested type (Dragons' Profession, stored in the Person documents) has no index of its own, so a
 * search on nested types alone may name an index that does not exist. Any other search fails when its index is missing.
 */
public class ElementIndexSearchAppenderNestedTest {
    private static final GraphElementSchemaProvider SCHEMA = new GraphElementSchemaProvider.Impl(Arrays.asList(
            new GraphVertexSchema.Impl("Person", new StaticIndexPartitions("person")),
            new GraphVertexSchema.Impl("Profession", new NestedIndexPartitions("profession"))), Collections.emptyList());

    private static SearchRequest search(String... labels) {
        SearchBuilder builder = new SearchBuilder();
        new ElementIndexSearchAppender().append(builder, new ElementControllerContext.Impl(null,
                new StepDescriptor(mock(Step.class)), ElementType.vertex, SCHEMA,
                Optional.of(new TraversalConstraint(__.has(T.label, P.within(labels)))), Collections.emptyList(), 0));
        return request(builder);
    }

    /** the search that checks a filter on vertices a hop reached */
    private static SearchRequest filter(String... labels) {
        VertexControllerContext context = mock(VertexControllerContext.class);
        when(context.getSchemaProvider()).thenReturn(SCHEMA);
        when(context.getBulkVertices()).thenReturn(Stream.of(labels)
                .map(label -> (Vertex) new PromiseVertex(new IdPromise(label + "1", label), Optional.empty(), null)).toJavaList());
        SearchBuilder builder = new SearchBuilder();
        new FilterIndexSearchAppender().append(builder, context);
        return request(builder);
    }

    private static SearchRequest request(SearchBuilder builder) {
        Client client = mock(Client.class);
        when(client.prepareSearch()).thenReturn(new SearchRequestBuilder(client, SearchAction.INSTANCE));
        return builder.build(client, false).request();
    }

    private static void assertSearches(SearchRequest search, String index, boolean mayBeMissing) {
        assertArrayEquals(new String[]{index}, search.indices());
        assertEquals(mayBeMissing, search.indicesOptions().ignoreUnavailable());
    }

    @Test
    public void testASearchOnANestedTypeAloneIgnoresAMissingIndex() {
        assertSearches(search("Profession"), "profession", true);
    }

    @Test
    public void testASearchOnATypeWithAnIndexFailsWhenItIsMissing() {
        for (String[] labels : new String[][]{{"Person"}, {"Person", "Profession"}}) {
            assertSearches(search(labels), "person", false);
        }
    }

    @Test
    public void testAFilterOnReachedVerticesFollowsTheSameRule() {
        assertSearches(filter("Profession", "Profession"), "profession", true);
        assertSearches(filter("Person"), "person", false);
        assertSearches(filter("Person", "Profession"), "person", false);
    }
}
