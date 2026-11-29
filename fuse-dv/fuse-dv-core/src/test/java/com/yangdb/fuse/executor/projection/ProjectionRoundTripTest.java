package com.yangdb.fuse.executor.projection;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.executor.ontology.schema.ProjectionTransformer;
import com.yangdb.fuse.executor.ontology.schema.load.DataTransformerContext;
import com.yangdb.fuse.executor.ontology.schema.load.DocumentBuilder;
import com.yangdb.fuse.executor.ontology.schema.load.GraphDataLoader;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.projection.ProjectionAssignment;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.Property;
import com.yangdb.fuse.model.results.Relationship;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.yangdb.fuse.model.GlobalConstants.ProjectionConfigs.ROW_ID;

/**
 * A row written by the projection cursor ({@link ProjectionTransformer}) and read back by {@link ProjectionReader}
 * is the same row: entities, tags, properties and relationships survive, and rows are numbered consecutively.
 */
public class ProjectionRoundTripTest {
    private static final ObjectMapper mapper = new ObjectMapper();
    private static Ontology.Accessor dragons;

    @BeforeClass
    public static void setUp() throws Exception {
        try (InputStream stream = Thread.currentThread().getContextClassLoader().getResourceAsStream("schema/Dragons.json")) {
            dragons = new Ontology.Accessor(mapper.readValue(stream, Ontology.class));
        }
    }

    private static Entity person(String id, String tag, String name) {
        return Entity.Builder.instance().withEID(id).withEType("Person").withETag(tag)
                .withProperties(Arrays.asList(new Property("name", name), new Property("gender", "FEMALE"))).build();
    }

    private static Assignment<Entity, Relationship> knows(String from, String to) {
        Relationship know = Relationship.Builder.instance().withRID("Know:" + from + "_" + to).withRType("Know")
                .withRTag("k").withEID1(from).withEID2(to).withETag1("p1").withETag2("p2").withDirectional(true).build();
        Assignment.Builder<Entity, Relationship> builder = Assignment.Builder.instance();
        return builder.withEntity(person(from, "p1", "Person " + from))
                .withEntity(person(to, "p2", "Person " + to))
                .withRelationship(know)
                .build();
    }

    @SuppressWarnings("unchecked")
    @Test
    public void rowsSurviveTheRoundTripAndAreNumberedConsecutively() {
        AssignmentsQueryResult.Builder<Entity, Relationship> results = AssignmentsQueryResult.Builder.instance();
        AssignmentsQueryResult<Entity, Relationship> page = results.withQueryId("q1").withCursorId("1").withTimestamp(1L)
                .withAssignments(Arrays.asList(knows("5", "35"), knows("7", "8"))).build();

        ProjectionTransformer transformer = new ProjectionTransformer(dragons, 5);
        DataTransformerContext<List<ProjectionAssignment>> context = transformer.transform(page, GraphDataLoader.Directive.INSERT);
        List<Map<String, Object>> documents = context.getEntities().stream()
                .map(DocumentBuilder::getNode)
                .map(node -> (Map<String, Object>) mapper.convertValue(node, Map.class))
                .collect(Collectors.toList());

        // numbering continues from the first row given, across rows, and on to the next page
        Assert.assertEquals(Arrays.asList(5L, 6L), documents.stream()
                .map(d -> ((Number) d.get(ROW_ID)).longValue()).collect(Collectors.toList()));
        Assert.assertEquals(7, transformer.nextRow());

        Assignment<Entity, Relationship> row = ProjectionReader.toAssignment(documents.get(0));
        Assert.assertEquals(2, row.getEntities().size());
        Entity p1 = row.getEntities().stream().filter(e -> e.geteID().equals("5")).findFirst().get();
        Assert.assertEquals("Person", p1.geteType());
        Assert.assertTrue(p1.geteTag().contains("p1"));
        Assert.assertEquals("Person 5", p1.getProperty("name").get().getValue());

        Assert.assertEquals(1, row.getRelationships().size());
        Relationship k = row.getRelationships().get(0);
        Assert.assertEquals("Know", k.getrType());
        Assert.assertEquals("k", k.getrTag());
        Assert.assertEquals("5", k.geteID1());
        Assert.assertEquals("35", k.geteID2());
        Assert.assertEquals("p1", k.geteTag1());
        Assert.assertEquals("p2", k.geteTag2());
    }
}
