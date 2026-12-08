package com.yangdb.fuse.executor.opensearch;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.typesafe.config.ConfigFactory;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.schema.IndexProvider;
import org.junit.After;
import org.junit.Assert;
import org.junit.Test;
import org.opensearch.common.settings.Settings;

import java.io.File;

/** ROADMAP 7.15, 7.20: the settings of new indices, per kind of index, from configuration. */
public class IndexSettingsTest {

    @After
    public void resetDefaults() {
        IndexSettings.reset();
    }

    private static Settings entitySettings() throws Exception {
        Ontology ont = new ObjectMapper().readValue(new File("../../distribution/resources/assembly/Dragons/ontology/Dragons.json"), Ontology.class);
        Ontology.Accessor acc = new Ontology.Accessor(ont);
        ElasticIndexProviderMappingFactory factory = new ElasticIndexProviderMappingFactory(null, null, ont, IndexProvider.Builder.generate(ont));
        return factory.generateSettings(acc, acc.entity$("Person"), IndexProvider.Builder.generate(ont).getEntity("Person").get(), "person");
    }

    private static Settings relationSettings() throws Exception {
        Ontology ont = new ObjectMapper().readValue(new File("../../distribution/resources/assembly/Dragons/ontology/Dragons.json"), Ontology.class);
        Ontology.Accessor acc = new Ontology.Accessor(ont);
        ElasticIndexProviderMappingFactory factory = new ElasticIndexProviderMappingFactory(null, null, ont, IndexProvider.Builder.generate(ont));
        return factory.generateSettings(acc, acc.relation$("Know"), IndexProvider.Builder.generate(ont).getRelation("Know").get(), "know");
    }

    /** characterization: what the generated settings held before 7.15 and 7.20, kept when nothing is configured */
    @Test
    public void testEntitySettingsKeepShardsReplicasAndSortOrder() throws Exception {
        Settings s = entitySettings();
        Assert.assertEquals("3", s.get("index.number_of_shards"));
        Assert.assertEquals("1", s.get("index.number_of_replicas"));
        Assert.assertEquals("asc", s.get("index.sort.order"));
        Assert.assertNotNull(s.get("index.sort.field"));
    }

    @Test
    public void testRelationSettingsKeepShardsReplicasAndSortOrder() throws Exception {
        Settings s = relationSettings();
        Assert.assertEquals("3", s.get("index.number_of_shards"));
        Assert.assertEquals("1", s.get("index.number_of_replicas"));
        Assert.assertEquals("asc", s.get("index.sort.order"));
    }

    @Test
    public void testEntityAndRelationIndicesDefaultToZstdNoDict() throws Exception {
        Assert.assertEquals("zstd_no_dict", entitySettings().get("index.codec"));
        Assert.assertEquals("zstd_no_dict", relationSettings().get("index.codec"));
    }

    @Test
    public void testSavedResultsIndexDefaultsToZstdOneShard() {
        Settings s = ElasticIndexProviderMappingFactory.projectionSettings();
        Assert.assertEquals("zstd", s.get("index.codec"));
        Assert.assertEquals("1", s.get("index.number_of_shards"));
        Assert.assertEquals("1", s.get("index.number_of_replicas"));
    }

    @Test
    public void testKnnIndexGetsNoCodec() {
        Settings s = IndexSettings.DEFAULTS.builder(IndexSettings.Kind.KNN).build();
        Assert.assertNull(s.get("index.codec"));
        Assert.assertEquals("3", s.get("index.number_of_shards"));
    }

    @Test
    public void testConfiguredShardsReplicasAndCodecs() throws Exception {
        IndexSettings.configure(ConfigFactory.parseString(
                "opensearch.index.shards=1\nopensearch.index.replicas=0\n"
                        + "opensearch.index.codec=best_compression\nopensearch.index.projection_codec=default"));
        Settings s = entitySettings();
        Assert.assertEquals("1", s.get("index.number_of_shards"));
        Assert.assertEquals("0", s.get("index.number_of_replicas"));
        Assert.assertEquals("best_compression", s.get("index.codec"));
        Settings p = ElasticIndexProviderMappingFactory.projectionSettings();
        Assert.assertEquals("0", p.get("index.number_of_replicas"));
        Assert.assertEquals("default", p.get("index.codec"));
    }

    @Test
    public void testEmptyCodecLeavesTheClusterDefault() throws Exception {
        IndexSettings.configure(ConfigFactory.parseString("opensearch.index.codec=\"\""));
        Assert.assertNull(entitySettings().get("index.codec"));
        Assert.assertEquals("zstd", ElasticIndexProviderMappingFactory.projectionSettings().get("index.codec"));
    }

    @Test
    public void testNothingConfiguredGivesTheDefaults() {
        IndexSettings s = IndexSettings.fromConfig(ConfigFactory.empty());
        Assert.assertEquals(3, s.shards());
        Assert.assertEquals(1, s.replicas());
        Assert.assertEquals("zstd_no_dict", s.codec(IndexSettings.Kind.RELATION));
        Assert.assertEquals("zstd", s.codec(IndexSettings.Kind.PROJECTION));
    }

    @Test
    public void testNonsenseCountsAreClamped() {
        IndexSettings s = new IndexSettings(0, -2, null, null);
        Assert.assertEquals(1, s.shards());
        Assert.assertEquals(0, s.replicas());
        Assert.assertEquals("", s.codec(IndexSettings.Kind.ENTITY));
    }
}
