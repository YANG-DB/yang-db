package com.yangdb.fuse.dispatcher.ontology;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.schema.IndexProvider;
import org.junit.Assert;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** ROADMAP F51.1: registered providers are checked, and each registration changes the provider's version */
public class DirectoryIndexProviderTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    static IndexProvider provider(String entity) throws Exception {
        return MAPPER.readValue("{\"ontology\":\"Flights\",\"entities\":[" + entity + "],\"relations\":[]}", IndexProvider.class);
    }

    static DirectoryIndexProvider empty() throws Exception {
        File dir = new File("target/f51-empty-providers");
        dir.mkdirs();
        return new DirectoryIndexProvider("target/f51-empty-providers");
    }

    @Test
    public void testEachRegistrationChangesTheVersion() throws Exception {
        DirectoryIndexProvider providers = empty();
        Assert.assertEquals(0L, providers.version("Flights"));
        providers.add(provider("{\"type\":\"Flight\",\"partition\":\"static\",\"props\":{\"values\":[\"flights\"]}}"));
        Assert.assertEquals(1L, providers.version("Flights"));
        providers.add(provider("{\"type\":\"Flight\",\"partition\":\"static\",\"props\":{\"values\":[\"flights2\"]}}"));
        Assert.assertEquals(2L, providers.version("Flights"));
        Assert.assertEquals(0L, providers.version("Dragons"));
    }

    @Test
    public void testARefusedProviderLeavesTheRegisteredOneInPlace() throws Exception {
        DirectoryIndexProvider providers = empty();
        IndexProvider good = provider("{\"type\":\"Flight\",\"partition\":\"static\",\"props\":{\"values\":[\"flights\"]}}");
        providers.add(good);
        try {
            providers.add(provider("{\"type\":\"Flight\",\"mapping\":\"Unknown\",\"partition\":\"static\",\"props\":{\"values\":[\"x\"]}}"));
            Assert.fail("an unknown mapping kind must be refused");
        } catch (FuseError.FuseErrorException e) {
            Assert.assertTrue(e.getError() instanceof FuseError.Refusal);
        }
        Assert.assertSame(good, providers.get("Flights").get());
        Assert.assertEquals(1L, providers.version("Flights"));
    }

    @Test
    public void testAProviderFileWithAnUnknownKindIsRefusedAtStartup() throws Exception {
        File dir = new File("target/f51-bad-providers");
        dir.mkdirs();
        Files.write(new File(dir, "Flights.conf").toPath(), ("{\"ontology\":\"Flights\",\"entities\":[{\"type\":\"Flight\","
                + "\"mapping\":\"Fliter\",\"partition\":\"static\",\"props\":{\"values\":[\"f\"]}}],\"relations\":[]}")
                .getBytes(StandardCharsets.UTF_8));
        try {
            new DirectoryIndexProvider("target/f51-bad-providers");
            Assert.fail("expected a refusal");
        } catch (FuseError.FuseErrorException e) {
            Assert.assertTrue(e.getError().getErrorDescription(), e.getError().getErrorDescription().contains("Fliter"));
        }
    }
}
