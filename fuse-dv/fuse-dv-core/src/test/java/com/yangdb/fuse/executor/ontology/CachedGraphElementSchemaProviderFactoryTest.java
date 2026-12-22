package com.yangdb.fuse.executor.ontology;

import com.yangdb.fuse.dispatcher.ontology.IndexProviderFactory;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.schema.IndexProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import org.junit.Assert;
import org.junit.Test;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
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

    /** ROADMAP F51.1 (R9): a provider registered again on this node changes its version, and the schema is rebuilt */
    @Test
    public void testTheSchemaIsRebuiltWhenTheIndexProviderVersionChanges() {
        AtomicInteger builds = new AtomicInteger();
        Map<String, Long> versions = new HashMap<>();
        CachedGraphElementSchemaProviderFactory factory = new CachedGraphElementSchemaProviderFactory(counting(builds));
        factory.setIndexProviderFactory(new IndexProviderFactory() {
            @Override
            public Optional<IndexProvider> get(String id) {
                return Optional.empty();
            }

            @Override
            public Collection<IndexProvider> getAll() {
                return Collections.emptyList();
            }

            @Override
            public IndexProvider add(IndexProvider provider) {
                return provider;
            }

            @Override
            public long version(String id) {
                return versions.getOrDefault(id, 0L);
            }
        });
        GraphElementSchemaProvider first = factory.get(ontology("Dragons"));
        Assert.assertSame(first, factory.get(ontology("Dragons")));
        Assert.assertEquals(1, builds.get());

        versions.put("Dragons", 1L);
        GraphElementSchemaProvider second = factory.get(ontology("Dragons"));
        Assert.assertNotSame(first, second);
        Assert.assertEquals(2, builds.get());
        Assert.assertSame(second, factory.get(ontology("Dragons")));
        Assert.assertEquals(2, builds.get());

        // another ontology's version is its own
        factory.get(ontology("Flights"));
        Assert.assertEquals(3, builds.get());
        Assert.assertSame(second, factory.get(ontology("Dragons")));
    }
}
