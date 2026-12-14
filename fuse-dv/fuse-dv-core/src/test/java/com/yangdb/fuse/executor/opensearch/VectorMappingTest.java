package com.yangdb.fuse.executor.opensearch;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.ontology.Property;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.schema.IndexProvider;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.opensearch.common.settings.Settings;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** ROADMAP F16: an ontology property of type knn_vector(...) maps to an OpenSearch knn_vector field. */
public class VectorMappingTest {

    @Before
    public void resetIndexSettings() {
        IndexSettings.reset(); // a static global: a test that ran earlier in the same JVM may have configured it
    }

    private static Ontology dragonsWithEmbedding(String type) throws Exception {
        Ontology ont = new ObjectMapper().readValue(new File("../../distribution/resources/assembly/Dragons/ontology/Dragons.json"), Ontology.class);
        ont.getProperties().add(new Property("embedding", "embedding", type));
        Ontology.Accessor acc = new Ontology.Accessor(ont);
        List<String> props = new ArrayList<>(acc.entity$("Person").getProperties());
        props.add("embedding");
        acc.entity$("Person").setProperties(props);
        return ont;
    }

    @Test
    public void testDefaultVectorMappingIsCosineLuceneHnsw() {
        Map<String, Object> m = ElasticIndexProviderMappingFactory.vectorMapping("knn_vector(384)");
        Assert.assertEquals("knn_vector", m.get("type"));
        Assert.assertEquals(384, m.get("dimension"));
        Map<?, ?> method = (Map<?, ?>) m.get("method");
        Assert.assertEquals("hnsw", method.get("name"));
        Assert.assertEquals("cosinesimil", method.get("space_type"));
        Assert.assertEquals("lucene", method.get("engine"));
    }

    @Test
    public void testSpaceTypeAndEngineCanBeChosen() {
        Map<?, ?> method = (Map<?, ?>) ElasticIndexProviderMappingFactory.vectorMapping("KNN_VECTOR( 8 , l2, faiss )").get("method");
        Assert.assertEquals("l2", method.get("space_type"));
        Assert.assertEquals("faiss", method.get("engine"));
    }

    @Test
    public void testMalformedVectorTypesAreRefused() {
        for (String bad : new String[]{"knn_vector", "knn_vector()", "knn_vector(x)", "knn_vector(0)", "knn_vector(4, a, b, c)", "knn_vector(99999)"}) {
            try {
                ElasticIndexProviderMappingFactory.vectorMapping(bad);
                Assert.fail(bad);
            } catch (FuseError.FuseErrorException e) {
                Assert.assertTrue(e.getError().getErrorDescription(), e.getError().getErrorDescription().contains("knn_vector") || e.getError().getErrorDescription().contains("dimension"));
            }
        }
    }

    @Test
    public void testEntityWithAVectorPropertyGetsTheMappingAndIndexKnn() throws Exception {
        Ontology ont = dragonsWithEmbedding("knn_vector(4)");
        Ontology.Accessor acc = new Ontology.Accessor(ont);
        IndexProvider provider = IndexProvider.Builder.generate(ont);
        ElasticIndexProviderMappingFactory factory = new ElasticIndexProviderMappingFactory(null, null, ont, provider);
        Settings settings = factory.generateSettings(acc, acc.entity$("Person"), provider.getEntity("Person").get(), "person");
        Assert.assertEquals("true", settings.get("index.knn"));
        // the zstd codecs are not allowed on a k-NN index
        Assert.assertNull(settings.get("index.codec"));
        String mapping = factory.generateEntityMapping(acc, acc.entity$("Person"), provider.getEntity("Person").get(), "person").toString();
        Assert.assertTrue(mapping, mapping.contains("embedding={type=knn_vector, dimension=4, method={name=hnsw, space_type=cosinesimil, engine=lucene}}"));
    }

    @Test
    public void testEntityWithoutAVectorPropertyHasNoIndexKnn() throws Exception {
        Ontology ont = dragonsWithEmbedding("knn_vector(4)");
        Ontology.Accessor acc = new Ontology.Accessor(ont);
        IndexProvider provider = IndexProvider.Builder.generate(ont);
        ElasticIndexProviderMappingFactory factory = new ElasticIndexProviderMappingFactory(null, null, ont, provider);
        Settings dragon = factory.generateSettings(acc, acc.entity$("Dragon"), provider.getEntity("Dragon").get(), "dragon");
        Assert.assertNull(dragon.get("index.knn"));
        Assert.assertEquals("zstd_no_dict", dragon.get("index.codec"));
    }
}
