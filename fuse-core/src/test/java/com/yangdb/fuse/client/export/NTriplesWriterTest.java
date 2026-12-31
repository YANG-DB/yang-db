package com.yangdb.fuse.client.export;

import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AttachedProperty;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.Property;
import com.yangdb.fuse.model.results.Relationship;
import com.yangdb.fuse.model.transport.cursor.CreateGraphCursorRequest.GraphFormat;
import org.eclipse.rdf4j.model.Model;
import org.eclipse.rdf4j.model.Value;
import org.eclipse.rdf4j.model.impl.LinkedHashModel;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.rio.helpers.StatementCollector;
import org.eclipse.rdf4j.rio.turtle.TurtleParser;
import org.junit.Assert;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.Collections;

import static java.util.Collections.singleton;

/** F48: a page of a graph as N-Triples. The output is read back with a Turtle parser (N-Triples is a subset of Turtle). */
public class NTriplesWriterTest {
    private static final String NS = "http://yangdb.org/";

    private static Entity entity(String type, String id, String tag, Property... properties) {
        Entity entity = new Entity();
        entity.seteType(type);
        entity.seteID(id);
        entity.seteTag(singleton(tag));
        entity.setProperties(Arrays.asList(properties));
        return entity;
    }

    private static Relationship relationship(String type, String id, String from, String to, Property... properties) {
        Relationship relationship = new Relationship();
        relationship.setrType(type);
        relationship.setrID(id);
        relationship.seteID1(from);
        relationship.seteTag1("A");
        relationship.seteID2(to);
        relationship.seteTag2("B");
        relationship.setProperties(Arrays.asList(properties));
        return relationship;
    }

    private static String write(Assignment graph) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new GraphWriterStrategy().writer(GraphFormat.NTRIPLES).get().writeGraph(out, graph);
        return out.toString("US-ASCII");
    }

    private static Assignment graph(Entity[] entities, Relationship... relationships) {
        Assignment.Builder builder = Assignment.Builder.instance();
        for (Entity e : entities) builder.withEntity(e);
        return builder.withRelationships(Arrays.asList(relationships)).build();
    }

    private static Model read(String triples) throws Exception {
        Model model = new LinkedHashModel();
        TurtleParser parser = new TurtleParser();
        parser.setRDFHandler(new StatementCollector(model));
        parser.parse(new ByteArrayInputStream(triples.getBytes("US-ASCII")), "");
        return model;
    }

    private static Value iri(String iri) {
        return SimpleValueFactory.getInstance().createIRI(iri);
    }

    private static boolean has(Model model, String subject, String predicate, Value object) {
        return model.contains(SimpleValueFactory.getInstance().createIRI(subject), SimpleValueFactory.getInstance().createIRI(predicate), object);
    }

    @Test
    public void testAnEntityIsATypedResourceWithItsProperties() throws Exception {
        Assert.assertEquals("<http://yangdb.org/Person/p1> <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> <http://yangdb.org/Person> .\n"
                        + "<http://yangdb.org/Person/p1> <http://yangdb.org/name> \"Ann\" .\n",
                write(graph(new Entity[]{entity("Person", "p1", "A", new Property("name", "Ann"))})));
    }

    @Test
    public void testValuesKeepTheirTypeAndText() throws Exception {
        SimpleValueFactory values = SimpleValueFactory.getInstance();
        String text = "say \"hi\"\n\u00e9\ud83d\udc09 \\ end";
        String triples = write(graph(new Entity[]{entity("Person", "p1", "A", new Property("name", text), new Property("height", 180),
                new Property("weight", 71.5), new Property("alive", true), new Property("nick", Arrays.asList("a", "b")),
                new Property("gone", null), new Property("location", Collections.singletonMap("lat", 1)))}));
        Model model = read(triples);
        String p1 = NS + "Person/p1";
        Assert.assertTrue(triples, has(model, p1, NS + "name", values.createLiteral(text)));
        Assert.assertTrue(triples, has(model, p1, NS + "height", values.createLiteral(180)));
        Assert.assertTrue(triples, has(model, p1, NS + "weight", values.createLiteral(71.5)));
        Assert.assertTrue(triples, has(model, p1, NS + "alive", values.createLiteral(true)));
        Assert.assertTrue(triples, has(model, p1, NS + "nick", values.createLiteral("a")));
        Assert.assertTrue(triples, has(model, p1, NS + "nick", values.createLiteral("b")));
        Assert.assertTrue(triples, has(model, p1, NS + "location", values.createLiteral("{\"lat\":1}")));
        // N-Triples has no surrogates; the parser above would accept them
        Assert.assertTrue(triples, triples.contains("\\u00E9\\U0001F409"));
        Assert.assertEquals("the type and 7 values, none for null", 8, model.size());
    }

    @Test
    public void testAttachedPropertiesAreWrittenToo() throws Exception {
        Entity entity = entity("Person", "p1", "A");
        AttachedProperty friends = new AttachedProperty();
        friends.setpName("friends");
        friends.setValue(3L);
        entity.setAttachedProperties(Collections.singletonList(friends));
        Assert.assertTrue(has(read(write(graph(new Entity[]{entity}))), NS + "Person/p1", NS + "friends",
                SimpleValueFactory.getInstance().createLiteral(3L)));
    }

    @Test
    public void testARelationshipIsOneTripleAndAStatementForItsProperties() throws Exception {
        Entity[] ends = {entity("Person", "p1", "A"), entity("Dragon", "d1", "B")};
        Model plain = read(write(graph(ends, relationship("Own", "o1", "p1", "d1"))));
        Assert.assertTrue(has(plain, NS + "Person/p1", NS + "Own", iri(NS + "Dragon/d1")));
        Assert.assertEquals(3, plain.size());

        Model described = read(write(graph(ends, relationship("Own", "o1", "p1", "d1", new Property("since", 1200)))));
        String statement = NS + "Own/o1";
        Assert.assertTrue(has(described, NS + "Person/p1", NS + "Own", iri(NS + "Dragon/d1")));
        Assert.assertTrue(has(described, statement, RDF.TYPE.toString(), RDF.STATEMENT));
        Assert.assertTrue(has(described, statement, RDF.SUBJECT.toString(), iri(NS + "Person/p1")));
        Assert.assertTrue(has(described, statement, RDF.PREDICATE.toString(), iri(NS + "Own")));
        Assert.assertTrue(has(described, statement, RDF.OBJECT.toString(), iri(NS + "Dragon/d1")));
        Assert.assertTrue(has(described, statement, NS + "since", SimpleValueFactory.getInstance().createLiteral(1200)));
        Assert.assertEquals(8, described.size());
    }

    @Test
    public void testNamesAreEncodedAndOwlIrisAreKept() throws Exception {
        Model model = read(write(graph(new Entity[]{entity("http://xmlns.com/foaf/0.1/Person", "a b/c>#", "A", new Property("first name", "x"))})));
        String subject = "http://xmlns.com/foaf/0.1/Person/a%20b%2Fc%3E%23";
        Assert.assertTrue(has(model, subject, RDF.TYPE.toString(), iri("http://xmlns.com/foaf/0.1/Person")));
        Assert.assertTrue(has(model, subject, NS + "first%20name", SimpleValueFactory.getInstance().createLiteral("x")));
    }

    @Test
    public void testEndsWithTheSameIdAreToldApartByTheirTag() throws Exception {
        Model model = read(write(graph(new Entity[]{entity("Person", "1", "A"), entity("Dragon", "1", "B")}, relationship("Own", "o1", "1", "1"))));
        Assert.assertTrue(has(model, NS + "Person/1", NS + "Own", iri(NS + "Dragon/1")));
    }

    @Test
    public void testAnEndThatIsNotInThePageIsRefused() throws Exception {
        try {
            write(graph(new Entity[]{entity("Person", "p1", "A")}, relationship("Own", "o1", "p1", "d1")));
            Assert.fail();
        } catch (FuseError.FuseErrorException e) {
            Assert.assertTrue(e.getError() instanceof FuseError.Refusal);
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("the type of d1"));
        }
    }

    @Test
    public void testArraysBigNumbersAndNullAttachedPropertiesAreWritten() throws Exception {
        Entity entity = entity("Person", "p1", "A", new Property("nick", new String[]{"a", "b"}),
                new Property("big", new java.math.BigInteger("99999999999999999999")));
        AttachedProperty nothing = new AttachedProperty();
        nothing.setpName("nothing");
        entity.setAttachedProperties(Collections.singletonList(nothing));
        Model model = read(write(graph(new Entity[]{entity})));
        Assert.assertTrue(has(model, NS + "Person/p1", NS + "nick", SimpleValueFactory.getInstance().createLiteral("b")));
        Assert.assertTrue(has(model, NS + "Person/p1", NS + "big",
                SimpleValueFactory.getInstance().createLiteral(new java.math.BigInteger("99999999999999999999"))));
        Assert.assertEquals(4, model.size());
    }

    @Test
    public void testAnEmptyGraphIsAnEmptyDocument() throws Exception {
        Assert.assertEquals("", write(graph(new Entity[0])));
    }

    @Test(expected = UnsupportedOperationException.class)
    public void testAPartOfAGraphIsNotWritten() throws Exception {
        new GraphWriterStrategy().writer(GraphFormat.XML).get().writeEdge(new ByteArrayOutputStream(), new Relationship());
    }
}
