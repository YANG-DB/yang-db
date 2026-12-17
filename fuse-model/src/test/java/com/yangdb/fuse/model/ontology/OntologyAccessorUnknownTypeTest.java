package com.yangdb.fuse.model.ontology;

import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;

/**
 * F12 P4: an entity or relationship type the ontology doesn't have, named in a query, is the caller's error: the
 * lookups throw a {@link FuseError.Refusal} (HTTP 400), not a plain {@link FuseError} (500). Code and text unchanged.
 */
public class OntologyAccessorUnknownTypeTest {
    private Ontology.Accessor accessor;

    @Before
    public void setUp() {
        Ontology ontology = new Ontology();
        ontology.setOnt("Dragons");
        ontology.setEntityTypes(Collections.singletonList(new EntityType("Dragon", "Dragon", Collections.emptyList())));
        ontology.setRelationshipTypes(Collections.singletonList(new RelationshipType("Fire", "Fire", true)));
        accessor = new Ontology.Accessor(ontology);
    }

    private static FuseError refusal(Runnable lookup) {
        try {
            lookup.run();
        } catch (FuseError.FuseErrorException e) {
            Assert.assertTrue("a refusal (400): " + e.getError(), e.getError() instanceof FuseError.Refusal);
            return e.getError();
        }
        Assert.fail("expected an unknown-type error");
        return null;
    }

    @Test
    public void testUnknownEntityTypeIsARefusalWithTheSameCodeAndText() {
        FuseError error = refusal(() -> accessor.$entity$("Wyvern"));
        Assert.assertEquals("No Ontology entity for value ", error.getErrorCode());
        Assert.assertEquals("No Ontology entity for value[Wyvern]", error.getErrorDescription());
        refusal(() -> accessor.entity$("Wyvern"));
        refusal(() -> accessor.eType$("Wyvern"));
    }

    @Test
    public void testUnknownRelationshipTypeIsARefusal() {
        FuseError error = refusal(() -> accessor.$relation$("Bite"));
        Assert.assertEquals("No Ontology Relation for value[Bite]", error.getErrorDescription());
        refusal(() -> accessor.relation$("Bite"));
    }

    @Test
    public void testKnownTypesStillResolve() {
        Assert.assertEquals("Dragon", accessor.$entity$("Dragon").geteType());
        Assert.assertEquals("Fire", accessor.$relation$("Fire").getrType());
    }
}
