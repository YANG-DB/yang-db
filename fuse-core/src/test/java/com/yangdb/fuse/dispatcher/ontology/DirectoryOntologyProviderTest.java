package com.yangdb.fuse.dispatcher.ontology;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.resourceInfo.FuseError;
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
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;

/**
 * KNOWN_ISSUES Q92: an ontology's name can't lead out of the ontology directory, its file is written whole or not at
 * all, and a broken file stops startup instead of being read as an empty ontology.
 */
public class DirectoryOntologyProviderTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Path REPO = Paths.get("..");
    private static final List<String> SHIPPED = Arrays.asList(
            "distribution/resources/assembly/Dragons/ontology/Dragons.json", "examples/flights/ontology/Flights.json",
            "examples/fraud/ontology/Fraud.json", "examples/icij/ontology/Offshore.json",
            "examples/openalex/ontology/OpenAlex.json", "docs/tutorial/sample/social/ontology/CarsOwners.json");

    /** the provider names its directory relative to the working directory */
    @Rule
    public TemporaryFolder folder = new TemporaryFolder(new File("target"));
    private File dir;

    @Before
    public void setUp() throws Exception {
        dir = folder.newFolder("ontology");
    }

    /** an engine start: the ontologies read from the directory */
    private DirectoryOntologyProvider start() throws Exception {
        return new DirectoryOntologyProvider("target/" + folder.getRoot().getName() + "/ontology");
    }

    private void bake(String fileName, String content) throws IOException {
        Files.write(new File(dir, fileName).toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    /** an ontology with one entity type */
    private static String json(String ont, String entityType) {
        return "{\"ont\":\"" + ont + "\",\"entityTypes\":[{\"eType\":\"" + entityType + "\",\"name\":\"" + entityType
                + "\",\"properties\":[]}],\"relationshipTypes\":[],\"properties\":[]}";
    }

    private static Ontology ontology(String ont, String entityType) throws IOException {
        return MAPPER.readValue(json(ont, entityType), Ontology.class);
    }

    private static String entityType(DirectoryOntologyProvider ontologies, String ont) {
        return ontologies.get(ont).get().getEntityTypes().get(0).geteType();
    }

    private static String[] files(File dir) {
        String[] names = dir.list((d, name) -> !name.startsWith("._"));
        Arrays.sort(names);
        return names;
    }

    @Test
    public void testAnAddedOntologyIsAnsweredAndReadBackAfterARestart() throws Exception {
        DirectoryOntologyProvider ontologies = start();
        Assert.assertFalse(ontologies.get("Flights").isPresent());
        Ontology added = ontologies.add(ontology("Flights", "Flight"));
        Assert.assertSame(added, ontologies.get("Flights").get());
        Assert.assertTrue("the mandatory fields are added", added.getEntityTypes().get(0).getProperties().containsAll(Arrays.asList("id", "type")));

        Assert.assertArrayEquals(new String[]{"Flights.json"}, files(dir));
        DirectoryOntologyProvider restarted = start();
        Assert.assertEquals(1, restarted.getAll().size());
        Assert.assertEquals(MAPPER.valueToTree(added), (Object) MAPPER.valueToTree(restarted.get("Flights").get()));
    }

    /** what add() writes must be readable: a file that isn't stops the next startup */
    @Test
    public void testEveryShippedOntologyIsReadBackAfterARestart() throws Exception {
        DirectoryOntologyProvider ontologies = start();
        for (String file : SHIPPED) {
            ontologies.add(MAPPER.readValue(REPO.resolve(file).toFile(), Ontology.class));
        }
        DirectoryOntologyProvider restarted = start();
        Assert.assertEquals(SHIPPED.size(), restarted.getAll().size());
        for (Ontology added : ontologies.getAll()) {
            Assert.assertEquals(MAPPER.valueToTree(added), (Object) MAPPER.valueToTree(restarted.get(added.getOnt()).get()));
        }
    }

    @Test
    public void testAnAddedOntologyReplacesTheRegisteredOne() throws Exception {
        bake("Flights.json", json("Flights", "Flight"));
        start().add(ontology("Flights", "Route"));
        Assert.assertArrayEquals(new String[]{"Flights.json"}, files(dir));
        Assert.assertEquals("Route", entityType(start(), "Flights"));
    }

    @Test
    public void testAnAddedOntologyReplacesTheBakedFileOfItsName() throws Exception {
        bake("sample.json", json("Flights", "Flight"));
        start().add(ontology("Flights", "Route"));
        Assert.assertArrayEquals(new String[]{"sample.json"}, files(dir));
        Assert.assertEquals("Route", entityType(start(), "Flights"));
    }

    @Test
    public void testAFileNamedAfterTheOntologyThatHoldsAnotherOneIsKept() throws Exception {
        bake("Flights.json", json("FlightEvents", "Event"));
        start().add(ontology("Flights", "Flight"));
        Assert.assertArrayEquals(new String[]{"Flights-2.json", "Flights.json"}, files(dir));
        DirectoryOntologyProvider restarted = start();
        Assert.assertEquals("Event", entityType(restarted, "FlightEvents"));
        Assert.assertEquals("Flight", entityType(restarted, "Flights"));
    }

    @Test
    public void testAnOntologyNamedAfterTheMappingProvidersFileLeavesItAlone() throws Exception {
        String mapping = "{\"source.ontology\":\"LogicalDragons\"}";
        bake("mapping.json", mapping);
        start().add(ontology("mapping", "Flight"));
        Assert.assertEquals(mapping, new String(Files.readAllBytes(new File(dir, "mapping.json").toPath()), StandardCharsets.UTF_8));
        Assert.assertEquals("Flight", entityType(start(), "mapping"));
    }

    @Test
    public void testTheLastOfTwoFilesOfAnOntologyWins() throws Exception {
        bake("a.json", json("Flights", "Flight"));
        bake("b.json", json("Flights", "Route"));
        Assert.assertEquals("Route", entityType(start(), "Flights"));
    }

    @Test
    public void testAnOntologyNameThatIsNotAFileNameIsRefused() throws Exception {
        DirectoryOntologyProvider ontologies = start();
        for (String name : new String[]{"../x", "a/b", "a\\b", "..", "", " ", "a\0b", ".x", null}) {
            Ontology ontology = ontology("x", "X");
            ontology.setOnt(name);
            try {
                ontologies.add(ontology);
                Assert.fail("must be refused: " + name);
            } catch (FuseError.FuseErrorException e) {
                Assert.assertTrue(e.getError() instanceof FuseError.Refusal);
            }
        }
        Assert.assertTrue(ontologies.getAll().isEmpty());
        Assert.assertEquals(0, files(dir).length);
        Assert.assertArrayEquals(new String[]{"ontology"}, files(folder.getRoot()));
    }

    @Test
    public void testAFailedWriteLeavesNoPartialFileAndTheRegisteredOntologyInPlace() throws Exception {
        bake("Flights.json", json("Flights", "Flight"));
        DirectoryOntologyProvider ontologies = start();
        // a directory that is not empty in the file's place: the rename over it fails
        Assert.assertTrue(new File(dir, "Flights.json").delete());
        Assert.assertTrue(new File(dir, "Flights.json/x").mkdirs());
        try {
            ontologies.add(ontology("Flights", "Route"));
            Assert.fail("the write must fail");
        } catch (UncheckedIOException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("[Flights]"));
        }
        Assert.assertArrayEquals(new String[]{"Flights.json"}, files(dir));
        Assert.assertEquals("Flight", entityType(ontologies, "Flights"));
    }

    @Test
    public void testABrokenFileStopsStartupNamingTheFile() throws Exception {
        // half a file, an empty one (what an interrupted write left before Q92), no object, a field of the wrong kind, an unknown field, a null list
        for (String broken : new String[]{"{\"ont\":\"Flig", "", "[]", "{\"ont\":\"Flights\",\"entityTypes\":5}",
                "{\"ont\":\"Flights\",\"entityTypse\":[]}", "{\"ont\":\"Flights\",\"properties\":null}"}) {
            bake("Flights.json", broken);
            try {
                start();
                Assert.fail("must stop startup: " + broken);
            } catch (FuseError.FuseErrorException e) {
                Assert.assertEquals("Flights.json", e.getError().getErrorDescription());
            }
        }
    }

    @Test
    public void testAHiddenFileIsNotAnOntology() throws Exception {
        bake("._Flights.json", "\0\5\26\7");
        bake("Flights.json", json("Flights", "Flight"));
        Assert.assertEquals(1, start().getAll().size());
    }

    /** the distribution's directory also holds mapping.json (for the mapping provider) and OntologyStructure.json */
    @Test
    public void testTheDistributionsDirectoryStartsWithItsOntologyOnly() throws Exception {
        for (File file : REPO.resolve("distribution/resources/assembly/Dragons/ontology").toFile().listFiles(f -> !f.isHidden())) {
            Files.copy(file.toPath(), new File(dir, file.getName()).toPath());
        }
        bake("DragonsTransformation.json", "{\"ont\":\"Dragons\",\"entityTypes\":[]}");
        DirectoryOntologyProvider ontologies = start();
        Assert.assertEquals(1, ontologies.getAll().size());
        Assert.assertTrue(ontologies.get("Dragons").get().getEntityTypes().size() > 1);
    }
}
