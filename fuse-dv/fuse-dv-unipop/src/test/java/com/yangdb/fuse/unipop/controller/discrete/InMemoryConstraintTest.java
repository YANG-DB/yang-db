package com.yangdb.fuse.unipop.controller.discrete;

import com.yangdb.fuse.unipop.structure.discrete.DiscreteVertex;
import org.apache.tinkerpop.gremlin.process.traversal.P;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.structure.T;
import org.junit.Assert;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/** Filtering an entity that has no documents of its own (ROADMAP F21) against its in-memory id and properties. */
public class InMemoryConstraintTest {
    private static DiscreteVertex airport() {
        Map<String, Object> properties = new HashMap<>();
        properties.put("city", "Mexico City");
        return new DiscreteVertex("AICM", "Airport", null, properties);
    }

    @Test
    public void labelIdAndProperties() {
        Assert.assertTrue(InMemoryConstraint.test(__.start().has(T.label, "Airport"), airport()));
        Assert.assertFalse(InMemoryConstraint.test(__.start().has(T.label, "Flight"), airport()));
        Assert.assertTrue(InMemoryConstraint.test(__.start().has(T.id, "AICM"), airport()));
        Assert.assertTrue(InMemoryConstraint.test(__.start().has("city", P.within("Mexico City", "Sydney")), airport()));
    }

    @Test
    public void theIdPropertyIsTheElementId() {
        // Cypher (a:Airport {id: 'AICM'}) filters a property named id; a derived vertex has only its element id
        Assert.assertTrue(InMemoryConstraint.test(__.start().and(__.start().has(T.label, "Airport"), __.start().has("id", P.eq("AICM"))), airport()));
        Assert.assertFalse(InMemoryConstraint.test(__.start().has("id", P.eq("SYD")), airport()));
    }

    @Test
    public void orAndNot() {
        Assert.assertTrue(InMemoryConstraint.test(__.start().or(__.start().has("city", "Sydney"), __.start().has("city", "Mexico City")), airport()));
        Assert.assertTrue(InMemoryConstraint.test(__.start().not(__.start().has("city", "Sydney")), airport()));
    }
}
