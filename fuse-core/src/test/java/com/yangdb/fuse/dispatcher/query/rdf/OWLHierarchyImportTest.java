package com.yangdb.fuse.dispatcher.query.rdf;

import com.yangdb.fuse.model.ontology.Ontology;
import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;

/** F47: what the OWL import keeps of rdfs:subClassOf and rdfs:subPropertyOf. */
public class OWLHierarchyImportTest {
    private static final String NS = "http://example.org/zoo#";
    private static final String OWL = "<rdf:RDF xmlns=\"" + NS + "\" xml:base=\"http://example.org/zoo\""
            + " xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\" xmlns:rdfs=\"http://www.w3.org/2000/01/rdf-schema#\""
            + " xmlns:owl=\"http://www.w3.org/2002/07/owl#\">"
            + "<owl:Ontology rdf:about=\"http://example.org/zoo\"/>"
            + "<owl:Class rdf:about=\"" + NS + "Animal\"/>"
            + "<owl:Class rdf:about=\"" + NS + "Dragon\"><rdfs:subClassOf rdf:resource=\"" + NS + "Animal\"/></owl:Class>"
            + "<owl:Class rdf:about=\"" + NS + "RedDragon\"><rdfs:subClassOf rdf:resource=\"" + NS + "Dragon\"/></owl:Class>"
            + "<owl:ObjectProperty rdf:about=\"" + NS + "knows\"><rdfs:domain rdf:resource=\"" + NS + "Animal\"/>"
            + "<rdfs:range rdf:resource=\"" + NS + "Animal\"/></owl:ObjectProperty>"
            + "<owl:ObjectProperty rdf:about=\"" + NS + "likes\"><rdfs:subPropertyOf rdf:resource=\"" + NS + "knows\"/>"
            + "<rdfs:domain rdf:resource=\"" + NS + "Animal\"/><rdfs:range rdf:resource=\"" + NS + "Animal\"/></owl:ObjectProperty>"
            + "</rdf:RDF>";

    private static final Ontology.Accessor ONTOLOGY = new Ontology.Accessor(
            new OWLToOntologyTransformer().transform("zoo", Collections.singletonList(OWL)));

    @Test
    public void testSubClassOfIsKeptAsTheParentType() {
        Assert.assertEquals(new HashSet<>(Arrays.asList(NS + "Animal", NS + "Dragon", NS + "RedDragon")),
                ONTOLOGY.subTypes(NS + "Animal"));
        Assert.assertEquals(Collections.singletonList(NS + "Dragon"), ONTOLOGY.$entity$(NS + "RedDragon").getParentType());
    }

    @Test
    public void testSubPropertyOfIsNotKeptBothRelationshipTypesAre() {
        // characterization: a relationship type has nowhere to keep its parent (docs/revival/F47_HIERARCHIES.md)
        Assert.assertTrue(ONTOLOGY.$relation(NS + "knows").isPresent());
        Assert.assertTrue(ONTOLOGY.$relation(NS + "likes").isPresent());
    }
}
