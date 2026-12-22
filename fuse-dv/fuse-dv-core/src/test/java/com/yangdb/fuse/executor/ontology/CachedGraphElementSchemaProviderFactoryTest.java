package com.yangdb.fuse.executor.ontology;

import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import org.junit.Assert;
import org.junit.Test;

import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;

/** the schema of an ontology is built once per engine process and reused by every query */
public class CachedGraphElementSchemaProviderFactoryTest {

    static Ontology ontology(String name) {
        Ontology ontology = new Ontology();
        ontology.setOnt(name);
        return ontology;
    }

    static GraphElementSchemaProviderFactory counting(AtomicInteger builds) {
        return ontology -> {
            builds.incrementAndGet();
            return new GraphElementSchemaProvider.Impl(Collections.emptyList(), Collections.emptyList());
        };
    }

    @Test
    public void testTheSchemaIsBuiltOncePerOntology() {
        AtomicInteger builds = new AtomicInteger();
        CachedGraphElementSchemaProviderFactory factory = new CachedGraphElementSchemaProviderFactory(counting(builds));
        GraphElementSchemaProvider first = factory.get(ontology("Dragons"));
        Assert.assertSame(first, factory.get(ontology("Dragons")));
        Assert.assertEquals(1, builds.get());
        factory.get(ontology("Flights"));
        Assert.assertEquals(2, builds.get());
    }
}
