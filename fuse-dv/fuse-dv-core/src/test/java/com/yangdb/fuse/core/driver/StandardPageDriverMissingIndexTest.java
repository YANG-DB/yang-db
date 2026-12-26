package com.yangdb.fuse.core.driver;

import com.codahale.metrics.MetricRegistry;
import com.typesafe.config.ConfigFactory;
import com.yangdb.fuse.dispatcher.cursor.Cursor;
import com.yangdb.fuse.dispatcher.cursor.LoggingCursor;
import com.yangdb.fuse.dispatcher.ontology.IndexProviderFactory;
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.executor.ontology.schema.OntologySchemas;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.ontology.EPair;
import com.yangdb.fuse.model.ontology.EntityType;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.ontology.RelationshipType;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.schema.IndexProvider;
import org.junit.Test;
import org.mockito.Mockito;
import org.opensearch.index.IndexNotFoundException;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.Collections;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.when;

/**
 * KNOWN_ISSUES Q87: a page whose search names an index that does not exist is a refusal (400) that names the ontology,
 * its types and the index, and says when the engine generated the provider; any other failed search stays an error (500).
 */
public class StandardPageDriverMissingIndexTest {
    private static Ontology flights() {
        return Ontology.OntologyBuilder.anOntology().withOnt("Flights")
                .withEntityTypes(Arrays.asList(new EntityType("Flight", "Flight", Collections.emptyList(), Arrays.asList("id", "type")),
                        new EntityType("Airport", "Airport", Collections.emptyList(), Arrays.asList("id", "type"))))
                .withRelationshipTypes(Collections.singletonList(new RelationshipType("DepartsFrom", "DepartsFrom", true)
                        .withEPairs(new EPair("Flight", "Airport"))))
                .build();
    }

    /** the error of a page whose cursor fails with {@code failure}, as the engine wires it (inside a logging cursor) */
    private static FuseError failedPage(RuntimeException failure, boolean registered) {
        Ontology ontology = flights();
        OntologyProvider ontologies = Mockito.mock(OntologyProvider.class);
        when(ontologies.get("Flights")).thenReturn(Optional.of(ontology));
        IndexProviderFactory providers = Mockito.mock(IndexProviderFactory.class);
        when(providers.get("Flights")).thenReturn(registered ? Optional.of(IndexProvider.Builder.generate(ontology)) : Optional.empty());
        Cursor cursor = Mockito.mock(Cursor.class);
        when(cursor.getNextResults(Mockito.anyInt())).thenThrow(failure);
        LoggingCursor logged = new LoggingCursor(cursor, LoggerFactory.getLogger(StandardPageDriverMissingIndexTest.class), new MetricRegistry());
        QueryResource query = new QueryResource(null, null, AsgQuery.Builder.start("q", "Flights").build(), null, null, null);
        StandardPageDriver driver = new StandardPageDriver(null, null, null, TraversalBudgetSettings.none(),
                new OntologySchemas(ConfigFactory.empty(), ontologies, providers));
        try {
            driver.nextResults(query, new CursorResource("1", logged, null, null), 10);
        } catch (FuseError.FuseErrorException e) {
            return e.getError();
        }
        fail("the failed search was answered with a page");
        return null;
    }

    @Test
    public void testAMissingIndexWithoutARegisteredProviderSaysSo() {
        FuseError error = failedPage(new IndexNotFoundException("flight"), false);
        assertTrue("400: " + error, error instanceof FuseError.Refusal);
        assertEquals("no index provider is registered for ontology Flights; the engine searched index flight for Flight, "
                + "which does not exist", error.getErrorDescription());
    }

    @Test
    public void testAMissingIndexOfARegisteredProviderIsNamedWithItsType() {
        FuseError error = failedPage(new IllegalStateException("wrapped", new IndexNotFoundException("departsfrom")), true);
        assertTrue("400: " + error, error instanceof FuseError.Refusal);
        assertEquals("index departsfrom does not exist; the index provider of ontology Flights names it for DepartsFrom",
                error.getErrorDescription());
    }

    @Test
    public void testAMissingIndexNoTypeIsStoredInIsNamedAlone() {
        assertEquals("index other does not exist; the index provider of ontology Flights names it",
                failedPage(new IndexNotFoundException("other"), true).getErrorDescription());
    }

    @Test
    public void testAnotherFailedSearchIsNotARefusal() {
        FuseError error = failedPage(new IllegalStateException("429 too many requests"), true);
        assertFalse("500: " + error, error instanceof FuseError.Refusal);
        assertEquals("429 too many requests", error.getErrorDescription());
    }
}
