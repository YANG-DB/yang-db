package com.yangdb.fuse.executor.ontology.schema;

import org.junit.Assert;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * ROADMAP F51.1 (R1): a Filter entity is safe because every search of the engine ANDs the schema's constraint
 * ({@code ConstraintSearchAppender}) or the Filter entity's query ({@code NeighbourhoodCursor}). This lists the code
 * that builds a search, as reviewed for F51.1: a new search path fails this test until it is reviewed for Filter
 * entities and added here.
 */
public class FilterEntitySearchPathsTest {
    private static final Pattern SEARCH = Pattern.compile("new (Promise)?ConstraintSearchAppender|prepareSearch\\(");

    /** reviewed: each one ANDs the constraint, reads no ontology entity, or is a client wrapper */
    private static final List<String> REVIEWED = Arrays.asList(
            // the Filter query is ANDed into the ids search (FilterVertexSchema.getQuery)
            "fuse-dv-core/src/main/java/com/yangdb/fuse/executor/cursor/discrete/NeighbourhoodCursor.java",
            // asks for no rows: only whether a cursor's Point in Time is still open (F35.3b)
            "fuse-dv-core/src/main/java/com/yangdb/fuse/core/driver/StandardCursorDriver.java",
            // client wrappers and stores of the engine's own indices
            "fuse-dv-core/src/main/java/com/yangdb/fuse/executor/mock/opensearch/MockClient.java",
            "fuse-dv-core/src/main/java/com/yangdb/fuse/executor/opensearch/TimeoutClientAdvisor.java",
            "fuse-dv-core/src/main/java/com/yangdb/fuse/executor/opensearch/logging/LoggingClient.java",
            "fuse-dv-core/src/main/java/com/yangdb/fuse/executor/projection/ProjectionAggregator.java",
            "fuse-dv-core/src/main/java/com/yangdb/fuse/executor/projection/ProjectionIndex.java",
            "fuse-dv-core/src/main/java/com/yangdb/fuse/executor/projection/ProjectionReader.java",
            "fuse-dv-core/src/main/java/com/yangdb/fuse/executor/projection/SavedResultsStore.java",
            "fuse-dv-core/src/main/java/com/yangdb/fuse/executor/resource/PersistentResourceStore.java",
            "fuse-dv-core/src/main/java/com/yangdb/fuse/executor/resource/SystemIndexApiKeyStore.java",
            // Derived entities: a Filter entity of a Derived entity is refused, one at the source is not read (Q89)
            "fuse-dv-unipop/src/main/java/com/yangdb/fuse/unipop/controller/discrete/DerivedVertexSearch.java",
            // the controllers: ConstraintSearchAppender ANDs the vertex schema's constraint, the Filter query with it
            "fuse-dv-unipop/src/main/java/com/yangdb/fuse/unipop/controller/discrete/DiscreteElementReduceController.java",
            "fuse-dv-unipop/src/main/java/com/yangdb/fuse/unipop/controller/discrete/DiscreteElementVertexController.java",
            "fuse-dv-unipop/src/main/java/com/yangdb/fuse/unipop/controller/discrete/DiscreteVertexController.java",
            "fuse-dv-unipop/src/main/java/com/yangdb/fuse/unipop/controller/discrete/DiscreteVertexFilterController.java",
            "fuse-dv-unipop/src/main/java/com/yangdb/fuse/unipop/controller/promise/PromiseElementVertexController.java",
            "fuse-dv-unipop/src/main/java/com/yangdb/fuse/unipop/controller/promise/PromiseVertexController.java",
            "fuse-dv-unipop/src/main/java/com/yangdb/fuse/unipop/controller/promise/PromiseVertexFilterController.java",
            "fuse-dv-unipop/src/main/java/com/yangdb/fuse/unipop/controller/search/SearchBuilder.java");

    private static TreeSet<String> searchPaths(Path root, String module) throws IOException {
        Path main = root.resolve(module).resolve("src/main/java");
        try (Stream<Path> files = Files.walk(main)) {
            return files.filter(f -> f.toString().endsWith(".java"))
                    .filter(f -> {
                        try {
                            return SEARCH.matcher(new String(Files.readAllBytes(f), StandardCharsets.UTF_8)).find();
                        } catch (IOException e) {
                            throw new RuntimeException(e);
                        }
                    })
                    .map(f -> root.relativize(f).toString().replace('\\', '/'))
                    .collect(Collectors.toCollection(TreeSet::new));
        }
    }

    @Test
    public void testEverySearchPathWasReviewedForFilterEntities() throws IOException {
        // the working directory of a module's tests is the module: fuse-dv/fuse-dv-core
        Path root = Paths.get("..").toAbsolutePath().normalize();
        TreeSet<String> found = searchPaths(root, "fuse-dv-core");
        found.addAll(searchPaths(root, "fuse-dv-unipop"));
        TreeSet<String> unreviewed = new TreeSet<>(found);
        unreviewed.removeAll(REVIEWED);
        Assert.assertTrue("search paths not reviewed for F51.1 Filter entities (does the search AND the schema "
                + "constraint?): " + unreviewed, unreviewed.isEmpty());
    }
}
