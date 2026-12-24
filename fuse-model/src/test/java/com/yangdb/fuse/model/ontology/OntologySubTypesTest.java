package com.yangdb.fuse.model.ontology;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.junit.Assert;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** F47: the types below a type, read from {@code EntityType.parentType}. */
public class OntologySubTypesTest {
    private static EntityType type(String name, String... parents) {
        return EntityType.Builder.get().withEType(name).withName(name).withParentType(Arrays.asList(parents)).build();
    }

    private static List<String> subTypes(String of, EntityType... types) {
        return new ArrayList<>(new Ontology.Accessor(
                Ontology.OntologyBuilder.anOntology().withEntityTypes(Arrays.asList(types)).build()).subTypes(of));
    }

    @Test
    public void testSubTypesAreTheTypeThenItsDescendantsInOntologyOrder() {
        Assert.assertEquals(Arrays.asList("Animal", "Reptile", "Dragon", "Horse"), subTypes("Animal",
                type("Dragon", "Reptile"), type("Reptile", "Animal"), type("Horse", "Animal"), type("Animal"), type("Guild")));
    }

    @Test
    public void testATypeWithoutSubTypesIsItself() {
        Assert.assertEquals(Collections.singletonList("Dragon"), subTypes("Dragon", type("Animal"), type("Dragon", "Animal")));
        Assert.assertEquals("a type the ontology doesn't have", Collections.singletonList("Wyvern"), subTypes("Wyvern", type("Animal")));
    }

    @Test
    public void testATypeReachedThroughTwoParentsIsListedOnce() {
        Assert.assertEquals(Arrays.asList("Animal", "Flying", "Dragon", "Reptile"), subTypes("Animal",
                type("Animal"), type("Flying", "Animal"), type("Reptile", "Animal"), type("Dragon", "Flying", "Reptile")));
    }

    @Test
    public void testACycleIsRefusedNamingItsTypes() {
        EntityType[] types = {type("Animal"), type("A", "Animal", "B"), type("B", "A"), type("Self", "Self"), type("Guild")};
        for (String of : Arrays.asList("Animal", "A", "Self")) {
            try {
                Assert.fail("expected a refusal, got " + subTypes(of, types));
            } catch (FuseError.FuseErrorException e) {
                Assert.assertTrue(e.getError() instanceof FuseError.Refusal);
                String cycle = of.equals("Self") ? "Self > Self" : "A > B > A";
                Assert.assertTrue(e.getError().getErrorDescription(), e.getError().getErrorDescription().endsWith(cycle));
            }
        }
        Assert.assertEquals("a type outside the cycle", Collections.singletonList("Guild"), subTypes("Guild", types));
    }

    @Test
    public void testParentTypeIsReadFromTheOntologyJson() throws Exception {
        Ontology ontology = new ObjectMapper().readValue("{\"ont\":\"o\",\"entityTypes\":[{\"eType\":\"Animal\",\"name\":\"Animal\"},"
                + "{\"eType\":\"Dragon\",\"name\":\"Dragon\",\"parentType\":[\"Animal\"]}]}", Ontology.class);
        Assert.assertEquals(Arrays.asList("Animal", "Dragon"), new ArrayList<>(new Ontology.Accessor(ontology).subTypes("Animal")));
    }
}
