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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.yangdb.fuse.model.GlobalConstants.EdgeSchema.DEST_TYPE;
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

    private static Entity entity(String type, String id, String... tags) {
        return Entity.Builder.instance().withEID(id).withEType(type).withETag(new HashSet<>(Arrays.asList(tags))).build();
    }

    private static Relationship relationship(String type, String tag, String id1, String tag1, String id2, String tag2) {
        return Relationship.Builder.instance().withRID(type + ":" + id1 + "_" + id2).withRType(type).withRTag(tag)
                .withEID1(id1).withETag1(tag1).withEID2(id2).withETag2(tag2).withDirectional(true).build();
    }

    /** the document one row is saved as */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> saved(Assignment<Entity, Relationship> row) {
        AssignmentsQueryResult.Builder<Entity, Relationship> results = AssignmentsQueryResult.Builder.instance();
        AssignmentsQueryResult<Entity, Relationship> page = results.withQueryId("q1").withCursorId("1").withTimestamp(1L)
                .withAssignments(Arrays.asList(row)).build();
        return mapper.convertValue(new ProjectionTransformer(dragons)
                .transform(page, GraphDataLoader.Directive.INSERT).getEntities().get(0).getNode(), Map.class);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> first(Map<String, Object> source, String field) {
        return ((List<Map<String, Object>>) source.get(field)).get(0);
    }

    /** Q109: Person 0 owns Dragon 0, which originated in Kingdom 0: three entities, one id */
    @Test
    public void testEntitiesOfDifferentTypesSharingAnIdKeepTheirOwnRelationships() {
        Assignment.Builder<Entity, Relationship> builder = Assignment.Builder.instance();
        Map<String, Object> document = saved(builder
                .withEntity(entity("Person", "0", "p"))
                .withEntity(entity("Dragon", "0", "d"))
                .withEntity(entity("Kingdom", "0", "k"))
                .withRelationship(relationship("Own", "o", "0", "p", "0", "d"))
                .withRelationship(relationship("OriginatedIn", "i", "0", "d", "0", "k"))
                .build());

        Map<String, Object> person = first(document, "Person");
        Map<String, Object> dragon = first(document, "Dragon");
        Map<String, Object> kingdom = first(document, "Kingdom");
        Assert.assertEquals("Dragon", first(person, "Own").get(DEST_TYPE));
        Assert.assertEquals("Kingdom", first(dragon, "OriginatedIn").get(DEST_TYPE));
        Assert.assertFalse(person.containsKey("OriginatedIn"));
        Assert.assertFalse(dragon.containsKey("Own"));
        Assert.assertFalse(kingdom.containsKey("Own"));
        Assert.assertFalse(kingdom.containsKey("OriginatedIn"));

        Assignment<Entity, Relationship> row = ProjectionReader.toAssignment(document);
        Assert.assertEquals(2, row.getRelationships().size());
        Relationship own = row.getRelationByTag("o").get();
        Assert.assertEquals("p", own.geteTag1());
        Assert.assertEquals("d", own.geteTag2());
        Relationship originatedIn = row.getRelationByTag("i").get();
        Assert.assertEquals("d", originatedIn.geteTag1());
        Assert.assertEquals("k", originatedIn.geteTag2());
    }

    /** one entity bound to two pattern nodes is one node of the row, with the relationships of both */
    @Test
    public void testAnEntityBoundToTwoTagsKeepsTheRelationshipsOfBoth() {
        Assignment.Builder<Entity, Relationship> builder = Assignment.Builder.instance();
        Map<String, Object> document = saved(builder
                .withEntity(entity("Person", "5", "a"))
                .withEntity(entity("Person", "7", "b"))
                .withEntity(entity("Person", "5", "c"))
                .withRelationship(relationship("Know", "k1", "7", "b", "5", "c"))
                .withRelationship(relationship("Know", "k2", "5", "a", "7", "b"))
                .withRelationship(relationship("Know", "k3", "5", "c", "7", "b"))
                .build());

        Assignment<Entity, Relationship> row = ProjectionReader.toAssignment(document);
        Assert.assertEquals(2, row.getEntities().size());
        Assert.assertEquals(3, row.getRelationships().size());
        Assert.assertEquals("5", row.getRelationByTag("k1").get().geteID2());
        Assert.assertEquals("5", row.getRelationByTag("k2").get().geteID1());
        Assert.assertEquals("5", row.getRelationByTag("k3").get().geteID1());
    }
}
