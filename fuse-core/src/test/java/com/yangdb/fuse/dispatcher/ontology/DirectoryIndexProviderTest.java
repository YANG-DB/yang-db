package com.yangdb.fuse.dispatcher.ontology;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.schema.IndexProvider;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * ROADMAP F51.1: registered providers are checked, and each registration changes the provider's version.
 * KNOWN_ISSUES Q86: a registered provider is written to the directory, so a restart reads it back.
 */
public class DirectoryIndexProviderTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    static IndexProvider provider(String entity) throws Exception {
        return MAPPER.readValue("{\"ontology\":\"Flights\",\"entities\":[" + entity + "],\"relations\":[]}", IndexProvider.class);
    }

    /** the provider names its directory relative to the working directory */
    @Rule
    public TemporaryFolder folder = new TemporaryFolder(new File("target"));
    private File dir;

    @Before
    public void setUp() throws Exception {
        dir = folder.newFolder("indexProvider");
    }

    /** an engine start: the providers read from the directory */
    private DirectoryIndexProvider start() throws Exception {
        return new DirectoryIndexProvider("target/" + folder.getRoot().getName() + "/indexProvider");
    }

    private void bake(String fileName, String content) throws IOException {
        Files.write(new File(dir, fileName).toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private static String flights(String ontology, String index) {
        return "{\"ontology\":\"" + ontology + "\",\"entities\":[{\"type\":\"Flight\",\"partition\":\"static\",\"props\":{\"values\":[\""
                + index + "\"]}}],\"relations\":[]}";
    }

    private static IndexProvider parse(String json) throws IOException {
        return MAPPER.readValue(json, IndexProvider.class);
    }

    private static String index(DirectoryIndexProvider providers, String ontology) {
        return providers.get(ontology).get().getEntity("Flight").get().getProps().getValues().get(0);
    }

    private static String[] files(File dir) {
        String[] names = dir.list((d, name) -> !name.startsWith("._"));
        Arrays.sort(names);
        return names;
    }

    @Test
    public void testEachRegistrationChangesTheVersion() throws Exception {
        DirectoryIndexProvider providers = start();
        Assert.assertEquals(0L, providers.version("Flights"));
        providers.add(provider("{\"type\":\"Flight\",\"partition\":\"static\",\"props\":{\"values\":[\"flights\"]}}"));
        Assert.assertEquals(1L, providers.version("Flights"));
        providers.add(provider("{\"type\":\"Flight\",\"partition\":\"static\",\"props\":{\"values\":[\"flights2\"]}}"));
        Assert.assertEquals(2L, providers.version("Flights"));
        Assert.assertEquals(0L, providers.version("Dragons"));
    }

    @Test
    public void testARefusedProviderLeavesTheRegisteredOneInPlace() throws Exception {
        DirectoryIndexProvider providers = start();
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
        bake("Flights.conf", "{\"ontology\":\"Flights\",\"entities\":[{\"type\":\"Flight\","
                + "\"mapping\":\"Fliter\",\"partition\":\"static\",\"props\":{\"values\":[\"f\"]}}],\"relations\":[]}");
        try {
            start();
            Assert.fail("expected a refusal");
        } catch (FuseError.FuseErrorException e) {
            Assert.assertTrue(e.getError().getErrorDescription(), e.getError().getErrorDescription().contains("Fliter"));
        }
    }

    @Test
    public void testAProviderFileThatIsNotJsonStopsStartupNamingTheFile() throws Exception {
        bake("FlightsIndexProvider.conf", "{\"ontology\":\"Flig");
        try {
            start();
            Assert.fail("half a provider file must not be skipped silently");
        } catch (FuseError.FuseErrorException e) {
            Assert.assertEquals("FlightsIndexProvider.conf", e.getError().getErrorDescription());
        }
    }

    @Test
    public void testAHiddenFileIsNotAProvider() throws Exception {
        bake("._FlightsIndexProvider.conf", "\0\5\26\7");
        bake("FlightsIndexProvider.conf", flights("Flights", "flights"));
        Assert.assertEquals(1, start().getAll().size());
    }

    @Test
    public void testARegisteredProviderIsReadBackAfterARestart() throws Exception {
        // Profession is nested in Person: the getters list it at the top level too, the file must not
        String posted = "{\"ontology\":\"People\",\"entities\":[{\"type\":\"Person\",\"partition\":\"static\",\"mapping\":\"Index\","
                + "\"props\":{\"values\":[\"people-2026\"]},\"nested\":[{\"type\":\"Profession\",\"partition\":\"nested\",\"mapping\":\"nested\","
                + "\"props\":{\"values\":[\"people-2026\"]}}]},{\"type\":\"Senior\",\"mapping\":\"Filter\",\"of\":\"Person\","
                + "\"query\":{\"term\":{\"level\":\"senior\"}}}],\"relations\":[{\"type\":\"Know\",\"partition\":\"static\",\"mapping\":\"Index\","
                + "\"props\":{\"values\":[\"know\"]},\"redundant\":[{\"side\":[\"entityB\"],\"name\":\"name\",\"redundant_name\":\"name\",\"type\":\"string\"}]}]}";
        IndexProvider added = start().add(parse(posted));

        DirectoryIndexProvider restarted = start();
        Assert.assertEquals(MAPPER.valueToTree(added), (Object) MAPPER.valueToTree(restarted.get("People").get()));
        Assert.assertEquals(0L, restarted.version("People"));

        restarted.add(restarted.get("People").get());
        Assert.assertEquals(MAPPER.valueToTree(added), (Object) MAPPER.valueToTree(start().get("People").get()));
        Assert.assertArrayEquals(new String[]{"PeopleIndexProvider.conf"}, files(dir));
    }

    @Test
    public void testARegisteredProviderReplacesTheBakedFileOfItsOntology() throws Exception {
        bake("sample.conf", flights("Flights", "baked"));
        start().add(parse(flights("Flights", "posted")));
        Assert.assertArrayEquals(new String[]{"sample.conf"}, files(dir));
        Assert.assertEquals("posted", index(start(), "Flights"));
    }

    @Test
    public void testTheLastOfTwoBakedFilesWinsAndIsTheOneReplaced() throws Exception {
        bake("a.conf", flights("Flights", "first"));
        bake("b.conf", flights("Flights", "second"));
        DirectoryIndexProvider providers = start();
        Assert.assertEquals("second", index(providers, "Flights"));
        providers.add(parse(flights("Flights", "posted")));
        Assert.assertEquals("posted", index(start(), "Flights"));
    }

    @Test
    public void testAFileNamedAfterTheOntologyThatHoldsAnotherOneIsKept() throws Exception {
        bake("FlightsIndexProvider.conf", flights("FlightEvents", "events"));
        start().add(parse(flights("Flights", "posted")));
        DirectoryIndexProvider restarted = start();
        Assert.assertEquals("events", index(restarted, "FlightEvents"));
        Assert.assertEquals("posted", index(restarted, "Flights"));
    }

    @Test
    public void testAnOntologyNameThatIsNotAFileNameIsRefused() throws Exception {
        DirectoryIndexProvider providers = start();
        for (String name : new String[]{"../Flights", "a/b", "a\\b", "..", "", " ", "a\0b", ".hidden", null}) {
            IndexProvider provider = parse(flights("x", "x"));
            provider.setOntology(name);
            try {
                providers.add(provider);
                Assert.fail("must be refused: " + name);
            } catch (FuseError.FuseErrorException e) {
                Assert.assertTrue(e.getError() instanceof FuseError.Refusal);
            }
        }
        Assert.assertTrue(providers.getAll().isEmpty());
        Assert.assertEquals(0, files(dir).length);
        Assert.assertArrayEquals(new String[]{"indexProvider"}, files(folder.getRoot()));
    }

    @Test
    public void testAFailedWriteLeavesNoPartialFileAndTheRegisteredProviderInPlace() throws Exception {
        bake("FlightsIndexProvider.conf", flights("Flights", "baked"));
        DirectoryIndexProvider providers = start();
        // a directory that is not empty in the file's place: the rename over it fails
        Assert.assertTrue(new File(dir, "FlightsIndexProvider.conf").delete());
        Assert.assertTrue(new File(dir, "FlightsIndexProvider.conf/x").mkdirs());
        try {
            providers.add(parse(flights("Flights", "posted")));
            Assert.fail("the write must fail");
        } catch (UncheckedIOException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("[Flights]"));
        }
        Assert.assertArrayEquals(new String[]{"FlightsIndexProvider.conf"}, files(dir));
        Assert.assertEquals("baked", index(providers, "Flights"));
        Assert.assertEquals(0L, providers.version("Flights"));
    }
}
