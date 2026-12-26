package com.yangdb.fuse.asg.strategy;

import com.yangdb.fuse.asg.validation.AsgEntityPropertiesValidatorStrategy;
import com.yangdb.fuse.asg.validation.AsgOntologyRelValidatorStrategy;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.asgQuery.AsgStrategyContext;
import com.yangdb.fuse.model.ontology.EPair;
import com.yangdb.fuse.model.ontology.EntityType;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.ontology.RelationshipType;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.query.entity.EUntyped;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.properties.SchematicEProp;
import com.yangdb.fuse.model.query.properties.constraint.ConstraintOp;
import com.yangdb.fuse.model.query.quant.QuantType;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.validation.ValidationResult;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * F47: a Cypher query for a class through the shipped rewrite pipeline. Dragons with a class {@code Animal} above
 * {@code Dragon} and {@code Horse}, which has no relationships of its own.
 */
public class CypherSubTypesM2Test {
    private static M2CypherPipelineTestSupport pipeline;

    private static void parent(Ontology ontology, String type, String parent) {
        ontology.getEntityTypes().stream().filter(e -> e.geteType().equals(type)).findFirst().get()
                .setParentType(Collections.singletonList(parent));
    }

    private static void addAnimal(Ontology ontology) {
        ontology.getEntityTypes().add(new EntityType("Animal", "Animal",
                new ArrayList<>(Collections.singletonList("name")), new ArrayList<>(Arrays.asList("id", "type"))));
        parent(ontology, "Dragon", "Animal");
        parent(ontology, "Horse", "Animal");
        // the file's pairs of 'own' are the numbers of the types, which no type has
        ontology.getRelationshipTypes().stream().filter(r -> r.getrType().equals("own")).findFirst().get()
                .setePairs(new ArrayList<>(Arrays.asList(new EPair("Person", "Dragon"), new EPair("Person", "Horse"))));
        RelationshipType chase = new RelationshipType("chase", "chase", true);
        chase.setePairs(new ArrayList<>(Collections.singletonList(new EPair("Dragon", "Horse"))));
        ontology.getRelationshipTypes().add(chase);
    }

    @BeforeClass
    public static void setUp() throws Exception {
        pipeline = new M2CypherPipelineTestSupport(CypherSubTypesM2Test::addAnimal);
    }

    private static EBase node(AsgQuery query, String tag) {
        return AsgQueryUtil.getByTag(query.getStart(), tag).get().geteBase();
    }

    private static void assertTypes(AsgQuery query, String tag, String... types) {
        EBase node = node(query, tag);
        Assert.assertEquals(EUntyped.class, node.getClass());
        Assert.assertEquals(new HashSet<>(Arrays.asList(types)), ((EUntyped) node).getvTypes());
    }

    private static void assertValid(AsgQuery query) {
        AsgStrategyContext context = new AsgStrategyContext(new Ontology.Accessor(pipeline.ontology));
        for (ValidationResult result : Arrays.asList(new AsgOntologyRelValidatorStrategy().apply(query, context),
                new AsgEntityPropertiesValidatorStrategy().apply(query, context))) {
            Assert.assertTrue(result.toString(), result.valid());
        }
    }

    /** Q80: refused, once per case below, with a message that names the relationship, the type that doesn't fit and why */
    private static void assertRefused(AsgQuery query, String... errors) {
        ValidationResult result = new AsgOntologyRelValidatorStrategy().apply(query,
                new AsgStrategyContext(new Ontology.Accessor(pipeline.ontology)));
        Assert.assertFalse(result.valid());
        List<String> expected = Arrays.stream(errors).map(e -> AsgOntologyRelValidatorStrategy.ERROR_2 + ":" + e).collect(Collectors.toList());
        List<String> actual = new ArrayList<>();
        result.errors().forEach(actual::add);
        Assert.assertEquals(expected, actual);
    }

    private static List<EProp> props(AsgQuery query, String tag) {
        int eNum = node(query, tag).geteNum();
        List<EProp> props = new ArrayList<>();
        AsgQueryUtil.<EPropGroup>elements(query, EPropGroup.class).stream()
                .filter(group -> AsgQueryUtil.ancestor(group, EEntityBase.class).get().geteNum() == eNum)
                .forEach(group -> addProps(group.geteBase(), props));
        return props;
    }

    private static void addProps(EPropGroup group, List<EProp> props) {
        props.addAll(group.getProps());
        group.getGroups().forEach(child -> addProps(child, props));
    }

    private static Set<String> projected(AsgQuery query, String tag) {
        return props(query, tag).stream().filter(p -> p.getProj() != null).map(EProp::getpType).collect(Collectors.toSet());
    }

    @Test
    public void testAClassMatchesItselfAndItsSubTypes() {
        AsgQuery query = pipeline.rewrite("MATCH (a:Animal) RETURN *");
        assertTypes(query, "a", "Animal", "Dragon", "Horse");
        assertValid(query);
    }

    @Test
    public void testATypeWithoutSubTypesStaysTyped() {
        EBase node = node(pipeline.rewrite("MATCH (d:Dragon) RETURN *"), "d");
        Assert.assertEquals(ETyped.class, node.getClass());
        Assert.assertEquals("Dragon", ((ETyped) node).geteType());
    }

    @Test
    public void testTheTargetOfARelationshipIsOfTheSubTypesTheRelationshipReaches() {
        AsgQuery query = pipeline.rewrite("MATCH (p:Person)-[o:own]->(a:Animal) RETURN *");
        assertTypes(query, "a", "Dragon", "Horse");
        assertValid(query);
        query = pipeline.rewrite("MATCH (a:Animal)<-[o:own]-(p:Person) RETURN *");
        assertTypes(query, "a", "Dragon", "Horse");
        assertValid(query);
    }

    @Test
    public void testARelationshipOfOneSubTypeLeavesThatTypeOnly() {
        AsgQuery query = pipeline.rewrite("MATCH (a:Animal)-[f:fire]->(b:Animal) RETURN *");
        Assert.assertEquals("Dragon", ((ETyped) node(query, "a")).geteType());
        Assert.assertEquals("Dragon", ((ETyped) node(query, "b")).geteType());
        assertValid(query);
    }

    @Test
    public void testANodeInTheMiddleIsOfTheTypesBothItsRelationshipsConnect() {
        AsgQuery query = pipeline.rewrite("MATCH (p:Person)-[o:own]->(a:Animal)-[f:fire]->(b:Dragon) RETURN *");
        Assert.assertEquals("Dragon", ((ETyped) node(query, "a")).geteType());
        assertValid(query);
    }

    @Test
    public void testAVariableLengthRelationshipExpandsBothEnds() {
        AsgQuery query = pipeline.rewrite("MATCH (a:Animal)-[:fire*1..3]->(b:Animal) WHERE a.name = 'Zorba' RETURN *");
        Assert.assertEquals("Dragon", ((ETyped) node(query, "a")).geteType());
        Assert.assertEquals("Dragon", ((ETyped) node(query, "b")).geteType());
        Assert.assertEquals(3, query.getVariableLength().getMaxHops());
        assertValid(query);
    }

    @Test
    public void testARelationshipNoTypeOfTheClassHasIsRefusedNamingTheClass() {
        AsgQuery query = pipeline.rewrite("MATCH (a:Animal)-[k:knows]->(p:Person) RETURN *");
        Assert.assertEquals("Animal", ((ETyped) node(query, "a")).geteType());
        assertRefused(query, "'knows' can't start at Animal (node 'a'), only at Person");
    }

    @Test
    public void testAConditionOnTheClassSearchesTheExactFieldAsForOneType() {
        for (String condition : Arrays.asList("a.name = 'Zorba'", "a.name STARTS WITH 'Zor'")) {
            AsgQuery query = pipeline.rewrite("MATCH (a:Animal) WHERE " + condition + " RETURN *");
            assertTypes(query, "a", "Animal", "Dragon", "Horse");
            List<EProp> conditions = props(query, "a").stream().filter(p -> p.getCon() != null).collect(Collectors.toList());
            Assert.assertEquals(1, conditions.size());
            Assert.assertEquals("name.keyword", ((SchematicEProp) conditions.get(0)).getSchematicName());
            assertValid(query);
        }
    }

    @Test
    public void testAnInferredTypeSearchesTheExactFieldToo() {
        // V1: in Cypher the condition puts a quantifier next to the relationship, and then no type is inferred
        AsgQuery query = pipeline.rewrite(AsgQuery.Builder.start("q", pipeline.ontology.getOnt()).next(AsgQuery.Builder.unTyped(1, "p"))
                .next(AsgQuery.Builder.rel(2, "own", Rel.Direction.R)).next(AsgQuery.Builder.unTyped(3, "b"))
                .next(AsgQuery.Builder.ePropGroup(4, EProp.of(5, "name", Constraint.of(ConstraintOp.eq, "Zorba")))).build());
        assertTypes(query, "b", "Dragon", "Horse");
        EProp condition = props(query, "b").stream().filter(p -> p.getCon() != null).findFirst().get();
        Assert.assertEquals("name.keyword", ((SchematicEProp) condition).getSchematicName());
    }

    @Test
    public void testAnUndirectedRelationshipBetweenDifferentSubTypesIsRefused() {
        // each side is Dragon or Horse; the validator asks every type of a node to fit the relationship as written
        AsgQuery query = pipeline.rewrite("MATCH (a:Animal)-[c:chase]-(b:Animal) RETURN *");
        assertTypes(query, "a", "Dragon", "Horse");
        String why = "; the node can be Dragon, Horse, and each of them has to fit"
                + "; an undirected relationship is checked as one that starts at node 'a', not in both directions";
        assertRefused(query, "'chase' can't start at Horse (node 'a'), only at Dragon" + why,
                "'chase' can't end at Dragon (node 'b'), only at Horse" + why);
    }

    @Test
    public void testAnUndirectedRelationshipWrittenFromItsSecondSideIsRefusedForAClassAsForOneType() {
        String why = "; an undirected relationship is checked as one that starts at node 'k', not in both directions";
        assertRefused(pipeline.rewrite("MATCH (k:Kingdom)-[o:originatedIn]-(a:Animal) RETURN *"),
                "'originatedIn' can't start at Kingdom (node 'k'), only at Dragon, Horse" + why,
                "'originatedIn' can't end at Dragon, Horse (node 'a'), only at Kingdom" + why);
        assertRefused(pipeline.rewrite("MATCH (k:Kingdom)-[o:originatedIn]-(d:Dragon) RETURN *"),
                "'originatedIn' can't start at Kingdom (node 'k'), only at Dragon, Horse" + why,
                "'originatedIn' can't end at Dragon (node 'd'), only at Kingdom" + why);
        assertValid(pipeline.rewrite("MATCH (k:Kingdom)<-[o:originatedIn]-(a:Animal) RETURN *"));
    }

    @Test
    public void testAnOrBranchOnlySomeSubTypesHaveIsRefused() {
        AsgQuery query = pipeline.rewrite(AsgQuery.Builder.start("q", pipeline.ontology.getOnt())
                .next(AsgQuery.Builder.typed(1, "Animal", "a")).next(AsgQuery.Builder.quant1(2, QuantType.some))
                .in(AsgQuery.Builder.rel(3, "fire", Rel.Direction.R).next(AsgQuery.Builder.typed(4, "Dragon", "d")),
                        AsgQuery.Builder.rel(5, "originatedIn", Rel.Direction.R).next(AsgQuery.Builder.typed(6, "Kingdom", "k")))
                .build());
        assertRefused(query, "'fire' can't start at Horse (node 'a'), only at Dragon"
                + "; the node can be Dragon, Horse, and each of them has to fit");
    }

    @Test
    public void testAnOptionalBranchOnlySomeSubTypesHaveIsRefused() {
        AsgQuery query = pipeline.rewrite(AsgQuery.Builder.start("q", pipeline.ontology.getOnt())
                .next(AsgQuery.Builder.typed(1, "Animal", "a")).next(AsgQuery.Builder.quant1(2, QuantType.all))
                .in(AsgQuery.Builder.rel(3, "originatedIn", Rel.Direction.R).next(AsgQuery.Builder.typed(4, "Kingdom", "k")),
                        AsgQuery.Builder.optional(5).next(AsgQuery.Builder.rel(6, "fire", Rel.Direction.R)
                                .next(AsgQuery.Builder.typed(7, "Dragon", "d"))))
                .build());
        assertRefused(query, "'fire' can't start at Horse (node 'a'), only at Dragon"
                + "; the node can be Dragon, Horse, and each of them has to fit");
    }

    @Test
    public void testAWholeNodeReturnsThePropertiesOfEverySubType() {
        AsgQuery query = pipeline.rewrite("MATCH (p:Person)-[o:own]->(a:Animal) WHERE a.name = 'Zorba' RETURN *");
        Set<String> projected = projected(query, "a");
        Assert.assertTrue(projected.toString(), projected.containsAll(Arrays.asList("name", "color", "weight")));
        Assert.assertFalse("the owner's properties: " + projected, projected.contains("firstName"));
    }

    @Test
    public void testAPropertyOfASubTypeCanBeReturned() {
        AsgQuery query = pipeline.rewrite("MATCH (a:Animal) WHERE a.name = 'Zorba' RETURN a.color");
        Assert.assertEquals(Collections.singleton("color"), projected(query, "a"));
        try {
            pipeline.rewrite("MATCH (a:Animal) RETURN a.firstName");
            Assert.fail("no Animal has a firstName");
        } catch (FuseError.FuseErrorException e) {
            Assert.assertTrue(e.getError().getErrorDescription().contains("has no property 'firstName'"));
        }
    }

    @Test
    public void testALabelPredicateNamesTheSubTypes() {
        AsgQuery query = pipeline.rewrite("MATCH (n) WHERE n:Animal RETURN *");
        List<EProp> conditions = props(query, "n").stream().filter(p -> p.getCon() != null).collect(Collectors.toList());
        Assert.assertEquals(1, conditions.size());
        Assert.assertEquals(ConstraintOp.inSet, conditions.get(0).getCon().getOp());
        Assert.assertEquals(Arrays.asList("Animal", "Dragon", "Horse"),
                ((List<?>) conditions.get(0).getCon().getExpr()).stream().sorted().collect(Collectors.toList()));
    }

    @Test
    public void testACyclicHierarchyIsRefusedForItsTypesOnly() throws Exception {
        M2CypherPipelineTestSupport cyclic = new M2CypherPipelineTestSupport(ontology -> {
            parent(ontology, "Dragon", "Horse");
            parent(ontology, "Horse", "Dragon");
        });
        try {
            cyclic.rewrite("MATCH (d:Dragon) RETURN *");
            Assert.fail("a cycle has no subtypes");
        } catch (FuseError.FuseErrorException e) {
            Assert.assertTrue(e.getError().getErrorDescription().contains("Dragon > Horse > Dragon"));
        }
        Assert.assertEquals("Person", ((ETyped) node(cyclic.rewrite("MATCH (p:Person) RETURN *"), "p")).geteType());
    }
}
