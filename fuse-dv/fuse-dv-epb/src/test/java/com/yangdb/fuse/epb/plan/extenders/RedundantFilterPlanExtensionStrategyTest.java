package com.yangdb.fuse.epb.plan.extenders;

import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.dispatcher.utils.PlanUtil;
import com.yangdb.fuse.executor.ontology.GraphElementSchemaProviderFactory;
import com.yangdb.fuse.model.OntologyTestUtils;
import com.yangdb.fuse.model.OntologyTestUtils.DRAGON;
import com.yangdb.fuse.model.OntologyTestUtils.PERSON;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.execution.plan.PlanAssert;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.entity.EntityFilterOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationFilterOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.properties.*;
import com.yangdb.fuse.model.query.quant.QuantType;
import com.yangdb.fuse.unipop.schemaProviders.*;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import javaslang.collection.Stream;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.structure.Direction;
import org.apache.tinkerpop.gremlin.structure.T;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.util.*;

import static com.yangdb.fuse.model.OntologyTestUtils.KNOW;
import static com.yangdb.fuse.model.OntologyTestUtils.OWN;
import static com.yangdb.fuse.model.OntologyTestUtils.START_DATE;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.*;
import static com.yangdb.fuse.model.query.properties.constraint.Constraint.of;
import static com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.eq;
import static com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.gt;
import static com.yangdb.fuse.model.query.Rel.Direction.L;
import static com.yangdb.fuse.model.query.Rel.Direction.R;
import static com.yangdb.fuse.model.query.Rel.Direction.RL;
import static com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.inSet;
import static com.yangdb.fuse.model.query.quant.QuantType.all;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Matchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class RedundantFilterPlanExtensionStrategyTest {
    @Before
    public void setup(){
        this.ontologyProvider = mock(OntologyProvider.class);
        when(ontologyProvider.get(any())).thenReturn(Optional.of(OntologyTestUtils.createDragonsOntologyShort()));

        this.schemaProviderFactory = ontology -> buildSchemaProvider(new Ontology.Accessor(ontology));
    }

    //region Test Methods
    @Test
    public void test_EConcreteRedundantFilterSplitPlan() {
        AsgQuery asgQuery = AsgQuery.Builder.start("name", "ont" )
                .next(typed(1, PERSON.type))
                .next(rel(2, OWN.getrType(), R)
                        .below(relProp(10, RelProp.of(10, START_DATE.type, of(eq, new Date())))))
                .next(concrete(3, "123", DRAGON.type, "B", "tag"))
                .build();

        Plan plan = new Plan(
                new EntityOp(AsgQueryUtil.element$(asgQuery, 1)),
                new RelationOp(AsgQueryUtil.element$(asgQuery, 2)),
                new RelationFilterOp(AsgQueryUtil.element$(asgQuery, 10)),
                new EntityOp(AsgQueryUtil.element$(asgQuery, 3)));

        RedundantFilterPlanExtensionStrategy strategy = new RedundantFilterPlanExtensionStrategy(this.ontologyProvider, this.schemaProviderFactory);

        List<Plan> extendedPlans = Stream.ofAll(strategy.extendPlan(Optional.of(plan), asgQuery)).toJavaList();

        assertEquals(extendedPlans.size(), 1);
        assertEquals(PlanUtil.first$(extendedPlans.get(0), RelationFilterOp.class).getAsgEbase().geteBase().getProps().size(),3);
        //first ePropGroup is the old eprop filter condition (non pushdown)
        assertTrue(PlanUtil.first$(extendedPlans.get(0), RelationFilterOp.class).getAsgEbase().geteBase().getProps().get(1) instanceof RedundantRelProp);
        Optional<RelProp> idRelProp = PlanUtil.first$(extendedPlans.get(0), RelationFilterOp.class).getAsgEbase().geteBase().getProps().stream().
                filter(r -> r instanceof RedundantRelProp && ((RedundantRelProp) r).getRedundantPropName().equals(GlobalConstants.EdgeSchema.DEST_ID)).findFirst();
        Assert.assertTrue(idRelProp.isPresent());
        Assert.assertEquals("123",idRelProp.get().getCon().getExpr());
    }

    @Test
    public void test_simpleQuery2RedundantFilterSplitPlan() {
        AsgQuery asgQuery = AsgQuery.Builder.start("name", "ont")
                .next(typed(1,  PERSON.type))
                .next(rel(2, OWN.getrType(), R)
                        .below(relProp(10, RelProp.of(10, START_DATE.type, of(eq, new Date())))))
                .next(typed(3,  DRAGON.type))
                .next(quant1(4, all))
                .in(ePropGroup(9, EProp.of(9, "firstName", of(eq, "value1")), EProp.of(9, "gender", of(gt, "value3")))
                        , rel(5, "4", R)
                                .next(unTyped( 6))
                        , rel(7, "5", R)
                                .below(relProp(11, RelProp.of(11, "deathDate", of(eq, "value5")), RelProp.of(11, "birthDate", of(eq, "value4"))))
                                .next(concrete(8, "concrete1", "3", "Concrete1", "D"))
                )
                .build();

        Plan plan = new Plan(
                new EntityOp(AsgQueryUtil.element$(asgQuery, 1)),
                new RelationOp(AsgQueryUtil.element$(asgQuery, 2)),
                new RelationFilterOp(AsgQueryUtil.element$(asgQuery, 10)),
                new EntityOp(AsgQueryUtil.element$(asgQuery, 3)),
                new EntityFilterOp(AsgQueryUtil.element$(asgQuery, 9)));

        RedundantFilterPlanExtensionStrategy strategy = new RedundantFilterPlanExtensionStrategy(this.ontologyProvider, this.schemaProviderFactory);

        List<Plan> extendedPlans = Stream.ofAll(strategy.extendPlan(Optional.of(plan), asgQuery)).toJavaList();

        assertEquals(extendedPlans.size(), 1);

        assertEquals(0,PlanUtil.first$(extendedPlans.get(0), EntityFilterOp.class).getAsgEbase().geteBase().getProps().size());
        assertEquals(4,PlanUtil.first$(extendedPlans.get(0), RelationFilterOp.class).getAsgEbase().geteBase().getProps().size());

        //first ePropGroup is the old eprop filter condition (non pushdown)
        assertTrue(PlanUtil.first$(extendedPlans.get(0), RelationFilterOp.class).getAsgEbase().geteBase().getProps().get(1) instanceof RedundantRelProp);
        assertTrue(PlanUtil.first$(extendedPlans.get(0), RelationFilterOp.class).getAsgEbase().geteBase().getProps().get(2) instanceof RedundantRelProp);

        Optional<RelProp> firstNameRelProp = PlanUtil.first$(extendedPlans.get(0), RelationFilterOp.class).getAsgEbase().geteBase().getProps().stream().
                filter(r -> r instanceof RedundantRelProp && ((RedundantRelProp) r).getRedundantPropName().equals("entityB.firstName")).findFirst();
        Assert.assertTrue(firstNameRelProp.isPresent());
        Optional<RelProp> typeRelProp = PlanUtil.first$(extendedPlans.get(0), RelationFilterOp.class).getAsgEbase().geteBase().getProps().stream().
                filter(r -> r instanceof RedundantRelProp && ((RedundantRelProp) r).getRedundantPropName().equals(GlobalConstants.EdgeSchema.DEST_TYPE)).findFirst();
        Assert.assertTrue(typeRelProp.isPresent());
        Assert.assertEquals("Dragon",((List<String>)typeRelProp.get().getCon().getExpr()).get(0));
    }

    @Test
    public void test_simpleQuery3() {
        AsgQuery asgQuery = AsgQuery.Builder.start("name", "ont")
                .next(typed(1, PERSON.type))
                .next(rel(2, OWN.getrType(), R)
                        .below(relProp(10, RelProp.of(0, START_DATE.type, of(eq, new Date(1000))))))
                .next(typed(3, DRAGON.type))
                .next(quant1(4, all))
                .in(ePropGroup(9, QuantType.all,
                        Stream.of(EProp.of(0, "name", of(eq, "value1"))),
                        Stream.of(EPropGroup.of(0, QuantType.some,
                                EPropGroup.of(0, EProp.of(0, "gender", of(eq, "male")), EProp.of(0, "color", of(eq, "red"))),
                                EPropGroup.of(0, EProp.of(0, "gender", of(eq, "female")), EProp.of(0, "color", of(eq, "blue")))))))
                .build();

        Plan plan = new Plan(
                new EntityOp(AsgQueryUtil.element$(asgQuery, 1)),
                new RelationOp(AsgQueryUtil.element$(asgQuery, 2)),
                new RelationFilterOp(AsgQueryUtil.element$(asgQuery, 10)),
                new EntityOp(AsgQueryUtil.element$(asgQuery, 3)),
                new EntityFilterOp(AsgQueryUtil.element$(asgQuery, 9)));

        RedundantFilterPlanExtensionStrategy strategy = new RedundantFilterPlanExtensionStrategy(this.ontologyProvider, this.schemaProviderFactory);

        List<Plan> extendedPlans = Stream.ofAll(strategy.extendPlan(Optional.of(plan), asgQuery)).toJavaList();

        assertEquals(extendedPlans.size(), 1);

        Plan actualPlan = extendedPlans.get(0);

        Plan expectedPlan = new Plan(
                new EntityOp(AsgQueryUtil.element$(asgQuery, 1)),
                new RelationOp(AsgQueryUtil.element$(asgQuery, 2)),
                new RelationFilterOp(AsgEBase.Builder.<RelPropGroup>get().withEBase(
                        RelPropGroup.of(10, QuantType.all,
                                Stream.of(
                                        RelProp.of(0, START_DATE.type, of(eq, new Date(1000))),
                                        RedundantRelProp.of(0, GlobalConstants.EdgeSchema.DEST_TYPE, "type", of(inSet, Collections.singletonList("Dragon"))),
                                        RedundantRelProp.of(0, GlobalConstants.EdgeSchema.DEST_NAME, "name", of(eq, "value1"))),
                                Stream.of(RelPropGroup.of(0, QuantType.some,
                                        RelPropGroup.of(0, RedundantRelProp.of(0, "entityB.gender", "gender", of(eq, "male"))),
                                        RelPropGroup.of(0, RedundantRelProp.of(0, "entityB.gender", "gender", of(eq, "female")))))))
                        .build()),
                new EntityOp(AsgQueryUtil.element$(asgQuery, 3)),
                new EntityFilterOp(AsgEBase.Builder.<EPropGroup>get().withEBase(
                        EPropGroup.of(9, QuantType.all,
                                EPropGroup.of(0, QuantType.some,
                                        EPropGroup.of(0, EProp.of(0, "gender", of(eq, "male")), EProp.of(0, "color", of(eq, "red"))),
                                        EPropGroup.of(0, EProp.of(0, "gender", of(eq, "female")), EProp.of(0, "color", of(eq, "blue"))))))
                        .build()));

        PlanAssert.assertEquals(expectedPlan, actualPlan);
    }

    /*
     * KNOWN_ISSUES Q23: the target of a hop is always entityB of the copy the hop reads, so its filters must go to
     * entityB.*, whichever way the hop runs. The schema below is built like the engine's
     * (GraphElementSchemaProviderJsonFactory): redundant fields on both ends, entityA.* for the first side and
     * entityB.* for the second, firstName declared on the first side only and name on the second only.
     */
    @Test
    public void backwardHopOnSameTypeFiltersTheTargetNotTheSource() {
        // (B:Person) <-[:know]- (A:Person {id: '0'}), planned from B: the hop to A runs backwards
        List<String> names = pushedDown(KNOW.getrType(), L, PERSON.type, PERSON.type, EProp.of(9, "id", of(eq, "0")));
        assertTrue(names.toString(), names.contains("entityB.id"));
        Assert.assertFalse("the filter must not land on the entity the hop came from: " + names, names.contains("entityA.id"));
    }

    @Test
    public void forwardHopOnSameTypeFiltersEntityB() {
        List<String> names = pushedDown(KNOW.getrType(), R, PERSON.type, PERSON.type, EProp.of(9, "id", of(eq, "0")));
        assertTrue(names.toString(), names.contains("entityB.id"));
        Assert.assertFalse(names.toString(), names.contains("entityA.id"));
    }

    @Test
    public void backwardHopIntoTheFirstSideUsesItsFieldsUnderEntityB() {
        // (d:Dragon) <-[:own]- (p:Person {id: '69', firstName: 'x'}), planned from d
        List<String> names = pushedDown(OWN.getrType(), L, DRAGON.type, PERSON.type,
                EProp.of(9, "id", of(eq, "69")), EProp.of(9, "firstName", of(eq, "x")));
        assertTrue(names.toString(), names.containsAll(Arrays.asList("entityB.id", "entityB.firstName", GlobalConstants.EdgeSchema.DEST_TYPE)));
        Assert.assertFalse(names.toString(), Stream.ofAll(names).exists(n -> n.startsWith("entityA.")));
    }

    @Test
    public void undirectedHopPushesOnlyWhatBothSidesCarry() {
        // firstName is redundant on the first side only: an undirected hop may read either copy, so it stays on the entity
        Plan extended = extend(OWN.getrType(), RL, DRAGON.type, PERSON.type,
                EProp.of(9, "id", of(eq, "69")), EProp.of(9, "firstName", of(eq, "x")));
        List<String> names = redundantNames(extended);
        assertTrue(names.toString(), names.contains("entityB.id"));
        Assert.assertFalse(names.toString(), names.contains("entityB.firstName") || names.contains("entityA.firstName"));
        assertTrue(Stream.ofAll(PlanUtil.first$(extended, EntityFilterOp.class).getAsgEbase().geteBase().getProps())
                .exists(p -> p.getpType().equals("firstName") && p.getCon() != null));
    }

    private Plan extend(String rType, com.yangdb.fuse.model.query.Rel.Direction dir, String fromType, String toType, EProp... filters) {
        AsgQuery asgQuery = AsgQuery.Builder.start("name", "ont")
                .next(typed(1, fromType, "from"))
                .next(rel(2, rType, dir)
                        .below(relProp(10, RelProp.of(10, START_DATE.type, of(eq, new Date(1000))))))
                .next(typed(3, toType, "to"))
                .next(quant1(4, all))
                .in(ePropGroup(9, filters))
                .build();
        Plan plan = new Plan(
                new EntityOp(AsgQueryUtil.element$(asgQuery, 1)),
                new RelationOp(AsgQueryUtil.element$(asgQuery, 2)),
                new RelationFilterOp(AsgQueryUtil.element$(asgQuery, 10)),
                new EntityOp(AsgQueryUtil.element$(asgQuery, 3)),
                new EntityFilterOp(AsgQueryUtil.element$(asgQuery, 9)));
        RedundantFilterPlanExtensionStrategy strategy = new RedundantFilterPlanExtensionStrategy(this.ontologyProvider,
                ontology -> buildBothSidesSchemaProvider(new Ontology.Accessor(ontology)));
        List<Plan> extended = Stream.ofAll(strategy.extendPlan(Optional.of(plan), asgQuery)).toJavaList();
        assertEquals(1, extended.size());
        return extended.get(0);
    }

    private List<String> pushedDown(String rType, com.yangdb.fuse.model.query.Rel.Direction dir, String fromType, String toType, EProp... filters) {
        return redundantNames(extend(rType, dir, fromType, toType, filters));
    }

    private static List<String> redundantNames(Plan plan) {
        return Stream.ofAll(PlanUtil.first$(plan, RelationFilterOp.class).getAsgEbase().geteBase().getProps())
                .filter(p -> p instanceof RedundantRelProp)
                .map(p -> ((RedundantRelProp) p).getRedundantPropName())
                .toJavaList();
    }

    /** Edge schemas as GraphElementSchemaProviderJsonFactory builds them: an OUT and an IN schema per pair (its fields as declared, not swapped). */
    static GraphElementSchemaProvider buildBothSidesSchemaProvider(Ontology.Accessor ont) {
        Iterable<GraphVertexSchema> vertexSchemas = Stream.ofAll(ont.entities())
                .map(entity -> (GraphVertexSchema) new GraphVertexSchema.Impl(entity.geteType(), new StaticIndexPartitions(Collections.singletonList("index"))))
                .toJavaList();
        List<GraphEdgeSchema> edgeSchemas = new ArrayList<>();
        for (com.yangdb.fuse.model.ontology.RelationshipType relation : ont.relations()) {
            for (com.yangdb.fuse.model.ontology.EPair pair : relation.getePairs()) {
                for (Direction direction : Arrays.asList(Direction.OUT, Direction.IN)) {
                    boolean out = direction == Direction.OUT;
                    edgeSchemas.add(new GraphEdgeSchema.Impl(
                            relation.getrType(),
                            new GraphElementConstraint.Impl(__.has(T.label, relation.getrType())),
                            Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList(GlobalConstants.EdgeSchema.SOURCE_ID),
                                    Optional.of(out ? pair.geteTypeA() : pair.geteTypeB()), side(ont, out ? "entityA" : "entityB"))),
                            Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList(GlobalConstants.EdgeSchema.DEST_ID),
                                    Optional.of(out ? pair.geteTypeB() : pair.geteTypeA()), side(ont, out ? "entityB" : "entityA"))),
                            direction,
                            Optional.of(new GraphEdgeSchema.DirectionSchema.Impl("direction", "out", "in")),
                            Optional.empty(),
                            Optional.of(new StaticIndexPartitions(Collections.singletonList("index"))),
                            Collections.emptyList()));
                }
            }
        }
        return new OntologySchemaProvider(ont.get(), new GraphElementSchemaProvider.Impl(vertexSchemas, edgeSchemas));
    }

    /** id and type on both sides; firstName declared for the first side, name for the second. */
    private static List<GraphRedundantPropertySchema> side(Ontology.Accessor ont, String side) {
        List<GraphRedundantPropertySchema> props = new ArrayList<>(Arrays.asList(
                new GraphRedundantPropertySchema.Impl("id", side + ".id", "string"),
                new GraphRedundantPropertySchema.Impl("type", side + ".type", "string")));
        props.add(side.equals("entityA") ?
                new GraphRedundantPropertySchema.Impl("firstName", "entityA.firstName", ont.property$("firstName").getType()) :
                new GraphRedundantPropertySchema.Impl("name", "entityB.name", ont.property$("name").getType()));
        return props;
    }
    //endregion

    //region Private Methods
    private GraphElementSchemaProvider buildSchemaProvider(Ontology.Accessor ont) {
        Iterable<GraphVertexSchema> vertexSchemas =
                Stream.ofAll(ont.entities())
                        .map(entity -> (GraphVertexSchema) new GraphVertexSchema.Impl(
                                entity.geteType(),
                                new StaticIndexPartitions(Collections.singletonList("index"))))
                        .toJavaList();

        Iterable<GraphEdgeSchema> edgeSchemas =
                Stream.ofAll(ont.relations())
                        .map(relation -> (GraphEdgeSchema) new GraphEdgeSchema.Impl(
                                relation.getrType(),
                                new GraphElementConstraint.Impl(__.has(T.label, relation.getrType())),
                                Optional.of(new GraphEdgeSchema.End.Impl(
                                        Collections.singletonList(GlobalConstants.EdgeSchema.SOURCE_ID),
                                        Optional.of(relation.getePairs().get(0).geteTypeA()))),
                                Optional.of(new GraphEdgeSchema.End.Impl(
                                        Collections.singletonList(GlobalConstants.EdgeSchema.DEST_ID),
                                        Optional.of(relation.getePairs().get(0).geteTypeB()),
                                        Arrays.asList(
                                                new GraphRedundantPropertySchema.Impl("firstName", "entityB.firstName", ont.property$("firstName").getType()),
                                                new GraphRedundantPropertySchema.Impl("name", GlobalConstants.EdgeSchema.DEST_NAME, ont.property$("name").getType()),
                                                new GraphRedundantPropertySchema.Impl("gender", "entityB.gender", ont.property$("gender").getType()),
                                                new GraphRedundantPropertySchema.Impl("id", GlobalConstants.EdgeSchema.DEST_ID, ont.property$("firstName").getType()),
                                                new GraphRedundantPropertySchema.Impl("type", GlobalConstants.EdgeSchema.DEST_TYPE, ont.property$("type").getType())
                                        ))),
                                Direction.OUT,
                                Optional.of(new GraphEdgeSchema.DirectionSchema.Impl("direction", "out", "in")),
                                Optional.empty(),
                                Optional.of(new StaticIndexPartitions(Collections.singletonList("index"))),
                                Collections.emptyList()))
                        .toJavaList();

        return new OntologySchemaProvider(ont.get(), new GraphElementSchemaProvider.Impl(vertexSchemas, edgeSchemas));
    }
    //endregion

    //region Fields
    private OntologyProvider ontologyProvider;
    private GraphElementSchemaProviderFactory schemaProviderFactory;
    //endregion

    /** Q32: a filter moved onto the relationship keeps the field variant the schema chose, under the copy's name */
    @Test
    public void aSchematicFilterMovesToTheSameFieldOfTheCopy() {
        com.yangdb.fuse.model.query.properties.constraint.Constraint con =
                com.yangdb.fuse.model.query.properties.constraint.Constraint.of(
                        com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.contains, "rax");
        Assert.assertEquals("entityB.name.keyword", RedundantFilterPlanExtensionStrategy.redundantSchematicName(
                new com.yangdb.fuse.model.query.properties.SchematicEProp(0, "name", "name.keyword", con), "name", "entityB.name"));
        Assert.assertEquals("entityB.color", RedundantFilterPlanExtensionStrategy.redundantSchematicName(
                new com.yangdb.fuse.model.query.properties.SchematicEProp(0, "color", "color", con), "color", "entityB.color"));
        Assert.assertEquals("entityB.name", RedundantFilterPlanExtensionStrategy.redundantSchematicName(
                com.yangdb.fuse.model.query.properties.EProp.of(0, "name", con), "name", "entityB.name"));
    }
}
