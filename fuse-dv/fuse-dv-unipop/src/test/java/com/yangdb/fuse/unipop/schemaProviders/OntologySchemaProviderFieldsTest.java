package com.yangdb.fuse.unipop.schemaProviders;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.structure.T;
import org.junit.Assert;
import org.junit.Test;

import java.util.Collections;
import java.util.Optional;

/**
 * The engine reads vertex schemas through OntologySchemaProvider, which rebuilds them against the ontology. Where a
 * vertex's id and renamed properties live (an existing event index, ROADMAP F21) must survive that: losing them made
 * ids fall back to the document _id and results lose renamed properties.
 */
public class OntologySchemaProviderFieldsTest {
    @Test
    public void idFieldAndRenamedPropertiesSurvive() throws Exception {
        Ontology ontology = new ObjectMapper().readValue(("{'ont':'F','entityTypes':[{'eType':'Flight','name':'Flight','properties':['price']}],"
                + "'relationshipTypes':[],'properties':[{'pType':'price','name':'price','type':'float'}]}").replace('\'', '"'), Ontology.class);
        GraphVertexSchema flight = new GraphVertexSchema.Impl("Flight", new GraphElementConstraint.Impl(__.has(T.label, "Flight")),
                Optional.empty(), Optional.of(new StaticIndexPartitions("flights")),
                Collections.singletonList(new GraphElementPropertySchema.Field("price", "float", "AvgTicketPrice")),
                Optional.of("FlightNum"));
        OntologySchemaProvider provider = new OntologySchemaProvider(ontology,
                new GraphElementSchemaProvider.Impl(Collections.singletonList(flight), Collections.emptyList()));

        GraphVertexSchema wrapped = provider.getVertexSchemas("Flight").iterator().next();
        Assert.assertEquals(Optional.of("FlightNum"), wrapped.getIdField());
        Assert.assertEquals("AvgTicketPrice", GraphElementPropertySchema.fieldOf(wrapped.getProperty("price").get()));
    }
}
