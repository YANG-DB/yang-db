package com.yangdb.fuse.gta.strategy.discrete;

import com.yangdb.fuse.dispatcher.gta.TranslationContext;
import com.yangdb.fuse.gta.strategy.common.EntityTranslationOptions;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.entity.EntityFilterOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.ontology.EntityType;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.ontology.Property;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.properties.RelProp;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.unipop.process.traversal.dsl.graph.__;
import com.yangdb.fuse.unipop.promise.Constraint;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.GraphTraversal;
import org.apache.tinkerpop.gremlin.structure.T;
import org.apache.tinkerpop.gremlin.process.traversal.P;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.*;
import static com.yangdb.fuse.model.query.Rel.Direction.R;
import static com.yangdb.fuse.model.query.properties.constraint.Constraint.of;
import static com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.eq;
import static com.yangdb.fuse.model.query.quant.QuantType.all;
import static org.mockito.Mockito.when;

/**
 * Created by Roman on 10/05/2017.
 */
public class EntityFilterOpTranslationStrategyTest {

    static AsgQuery simpleQuery2(String queryName, String ontologyName) {
        return AsgQuery.Builder.start(queryName, ontologyName)
                .next(typed(1, "1", "A"))
                .next(rel(2, "1", R).below(relProp(10, RelProp.of(10, "2", of(eq, "value2")))))
                .next(typed(3, "2", "B"))
                .next(quant1(4, all))
                .in(ePropGroup(9, EProp.of(9, "1", of(eq, "value1")), EProp.of(9, "2", of(eq, 30)))
                        , rel(5, "4", R)
                                .next(unTyped(6, "C"))
                        , rel(7, "5", R)
                                .below(relProp(11, RelProp.of(11, "5", of(eq, "value5")), RelProp.of(11, "4", of(eq, "value4"))))
                                .next(concrete(8, "concrete1", "3", "Concrete1", "D"))
                )
                .build();
    }

    static AsgQuery simpleQuery3(String queryName, String ontologyName) {
        return AsgQuery.Builder.start(queryName, ontologyName)
                .next(typed(1, "1", "A"))
                .next(rel(2, "1", R).below(relProp(10, RelProp.of(10, "2", of(eq, "value2")))))
                .next(concrete(3, "12345678", "2", "2", "B"))
                .next(quant1(4, all))
                .in(ePropGroup(9, EProp.of(9, "1", of(eq, "value1")), EProp.of(9, "2", of(eq, 30)))
                        , rel(5, "4", R)
                                .next(unTyped(6, "C"))
                        , rel(7, "5", R)
                                .below(relProp(11, RelProp.of(11, "5", of(eq, "value5")), RelProp.of(11, "4", of(eq, "value4"))))
                                .next(concrete(8, "concrete1", "2", "Concrete1", "D"))
                )
                .build();
    }


    @Test
    public void test_entity3_filter9() throws Exception {
        AsgQuery query = simpleQuery2("name", "ontName");
        Plan plan = new Plan(
                new EntityOp(AsgQueryUtil.<EEntityBase>element(query, 3).get()),
                new EntityFilterOp(AsgQueryUtil.<EPropGroup>element(query, 9).get())
        );

        Ontology ontology = Mockito.mock(Ontology.class);
        when(ontology.getEntityTypes()).thenAnswer(invocationOnMock ->
                {
                    ArrayList<EntityType> entityTypes = new ArrayList<>();
                    entityTypes.add(EntityType.Builder.get()
                            .withEType("2").withName("Person").build());
                    return entityTypes;
                }
        );
        when(ontology.getProperties()).then(invocationOnMock -> {
            Property nameProperty = new Property();
            nameProperty.setpType("1");
            nameProperty.setName("name");
            nameProperty.setType("string");

            Property ageProperty = new Property();
            ageProperty.setpType("2");
            ageProperty.setName("age");
            ageProperty.setType("int");

            return new HashSet<>(Arrays.asList(nameProperty, ageProperty));
        });

        TranslationContext context = Mockito.mock(TranslationContext.class);
        when(context.getOnt()).thenAnswer(invocationOnMock -> new Ontology.Accessor(ontology));

        EntityFilterOpTranslationStrategy strategy = new EntityFilterOpTranslationStrategy(EntityTranslationOptions.none);
        GraphTraversal actualTraversal = strategy.translate(
                __.start().has("willBeDeleted", "doesnt matter"),
                new PlanWithCost<>(plan, null),
                plan.getOps().get(1),
                context);

        GraphTraversal expectedTraversal = __.start()
                .has(GlobalConstants.HasKeys.CONSTRAINT,
                        Constraint.by(__.start().and(
                                __.start().has(T.label, "Person"),
                                __.start().and(__.start().has("name", "value1"),
                                        __.start().has("age", 30)))));

        Assert.assertEquals(expectedTraversal, actualTraversal);
    }

    @Test
    public void test_entity3_filter9_scoreOrder() throws Exception {
        AsgQuery query = simpleQuery2("name", "ontName");
        Plan plan = new Plan(
                new EntityOp(AsgQueryUtil.<EEntityBase>element(query, 3).get()),
                new EntityFilterOp(AsgQueryUtil.<EPropGroup>element(query, 9).get())
        );

        Ontology ontology = Mockito.mock(Ontology.class);
        when(ontology.getEntityTypes()).thenAnswer(invocationOnMock ->
                {
                    ArrayList<EntityType> entityTypes = new ArrayList<>();
                    entityTypes.add(EntityType.Builder.get()
                            .withEType("2").withName("Person").build());
                    return entityTypes;
                }
        );
        when(ontology.getProperties()).then(invocationOnMock -> {
            Property nameProperty = new Property();
            nameProperty.setpType("1");
            nameProperty.setName("name");
            nameProperty.setType("string");

            Property ageProperty = new Property();
            ageProperty.setpType("2");
            ageProperty.setName("age");
            ageProperty.setType("int");

            return new HashSet<>(Arrays.asList(nameProperty, ageProperty));
        });

        TranslationContext context = Mockito.mock(TranslationContext.class);
        when(context.getScoreOrder()).thenReturn(java.util.Optional.of(7L));
        when(context.getOnt()).thenAnswer(invocationOnMock -> new Ontology.Accessor(ontology));

        EntityFilterOpTranslationStrategy strategy = new EntityFilterOpTranslationStrategy(EntityTranslationOptions.none);
        GraphTraversal actualTraversal = strategy.translate(
                __.start().has("willBeDeleted", "doesnt matter"),
                new PlanWithCost<>(plan, null),
                plan.getOps().get(1),
                context);

        GraphTraversal expectedTraversal = __.start()
                .has(GlobalConstants.HasKeys.CONSTRAINT,
                        Constraint.by(__.start().and(
                                __.start().has(T.label, "Person"),
                                __.start().and(__.start().has("name", "value1"),
                                        __.start().has("age", 30)))))
                .has(GlobalConstants.HasKeys.SCORE_ORDER, 7L);

        Assert.assertEquals(expectedTraversal, actualTraversal);
    }

    @Test
    public void test_entity3_filter9_none() throws Exception {
        AsgQuery query = simpleQuery2("name", "ontName");
        Plan plan = new Plan(
                new EntityOp(AsgQueryUtil.<EEntityBase>element(query, 3).get()),
                new EntityFilterOp(AsgQueryUtil.<EPropGroup>element(query, 9).get())
        );

        Ontology ontology = Mockito.mock(Ontology.class);
        when(ontology.getEntityTypes()).thenAnswer(invocationOnMock ->
                {
                    ArrayList<EntityType> entityTypes = new ArrayList<>();
                    entityTypes.add(EntityType.Builder.get()
                            .withEType("2").withName("Person").build());
                    return entityTypes;
                }
        );
        when(ontology.getProperties()).then(invocationOnMock -> {
            Property nameProperty = new Property();
            nameProperty.setpType("1");
            nameProperty.setName("name");
            nameProperty.setType("string");

            Property ageProperty = new Property();
            ageProperty.setpType("2");
            ageProperty.setName("age");
            ageProperty.setType("int");

            return new HashSet<>(Arrays.asList(nameProperty, ageProperty));
        });

        TranslationContext context = Mockito.mock(TranslationContext.class);
        when(context.getOnt()).thenAnswer(invocationOnMock -> new Ontology.Accessor(ontology));

        EntityFilterOpTranslationStrategy strategy = new EntityFilterOpTranslationStrategy(EntityTranslationOptions.none);
        GraphTraversal actualTraversal = strategy.translate(
                __.start().has("willBeDeleted", "doesnt matter"),
                new PlanWithCost<>(plan, null),
                plan.getOps().get(1),
                context);

        GraphTraversal expectedTraversal = __.start()
                .has(GlobalConstants.HasKeys.CONSTRAINT,
                        Constraint.by(__.start().and(
                                __.start().has(T.label, "Person"),
                                __.start().and(__.start().has("name", "value1"),
                                        __.start().has("age", 30)))));

        Assert.assertEquals(expectedTraversal, actualTraversal);
    }

    @Test
    public void test_entity1_rel2_entity3_filter9() {
        AsgQuery query = simpleQuery2("name", "ontName");
        Plan plan = new Plan(
                new EntityOp(AsgQueryUtil.<EEntityBase>element(query, 1).get()),
                new RelationOp(AsgQueryUtil.<Rel>element(query, 2).get()),
                new EntityOp(AsgQueryUtil.<EEntityBase>element(query, 3).get()),
                new EntityFilterOp(AsgQueryUtil.<EPropGroup>element(query, 9).get())
        );

        Ontology ontology = Mockito.mock(Ontology.class);
        when(ontology.getEntityTypes()).thenAnswer(invocationOnMock ->
                {
                    ArrayList<EntityType> entityTypes = new ArrayList<>();
                    entityTypes.add(EntityType.Builder.get()
                            .withEType("2").withName("Person").build());
                    return entityTypes;
                }
        );
        when(ontology.getProperties()).then(invocationOnMock -> {
            Property nameProperty = new Property();
            nameProperty.setpType("1");
            nameProperty.setName("name");
            nameProperty.setType("string");

            Property ageProperty = new Property();
            ageProperty.setpType("2");
            ageProperty.setName("age");
            ageProperty.setType("int");

            return new HashSet<>(Arrays.asList(nameProperty, ageProperty));
        });

        TranslationContext context = Mockito.mock(TranslationContext.class);
        when(context.getOnt()).thenAnswer(invocationOnMock -> new Ontology.Accessor(ontology));

        EntityFilterOpTranslationStrategy strategy = new EntityFilterOpTranslationStrategy(EntityTranslationOptions.none);

        GraphTraversal actualTraversal = strategy.translate(__.start(), new PlanWithCost<>(plan, null), plan.getOps().get(3), context);
        // B's type is part of the filter: the has(label) appended for B is removed before the filter is built,
        // and without it any entity reached through the relation passes (KNOWN_ISSUES Q2: horses as dragons)
        GraphTraversal expectedTraversal = __.start()
                .outE(GlobalConstants.Labels.PROMISE_FILTER)
                .has(GlobalConstants.HasKeys.CONSTRAINT,
                        Constraint.by(__.start().and(
                                __.start().has(T.label, P.eq("Person")),
                                __.start().and(
                                        __.start().has("name", "value1"),
                                        __.start().has("age", 30)))))
                .otherV().as("B");

        Assert.assertEquals(expectedTraversal, actualTraversal);
    }

    /**
     * ROADMAP F51.1 (R3): a hop into a Filter entity (BlackDragon) is checked at the far end under the Filter entity's
     * own label; the unipop far-end check reads the base's documents and ANDs the Filter query.
     */
    @Test
    public void testHopIntoFilterEntityIsCheckedAtTheFarEndByItsLabel() {
        AsgQuery query = AsgQuery.Builder.start("name", "ontName")
                .next(typed(1, "1", "A"))
                .next(rel(2, "1", R))
                .next(typed(3, "3", "B"))
                .next(ePropGroup(9))
                .build();
        Plan plan = new Plan(
                new EntityOp(AsgQueryUtil.<EEntityBase>element(query, 1).get()),
                new RelationOp(AsgQueryUtil.<Rel>element(query, 2).get()),
                new EntityOp(AsgQueryUtil.<EEntityBase>element(query, 3).get()),
                new EntityFilterOp(AsgQueryUtil.<EPropGroup>element(query, 9).get())
        );

        Ontology ontology = Mockito.mock(Ontology.class);
        when(ontology.getEntityTypes()).thenAnswer(invocationOnMock -> Arrays.asList(
                EntityType.Builder.get().withEType("2").withName("Dragon").build(),
                EntityType.Builder.get().withEType("3").withName("BlackDragon").build()));
        when(ontology.getProperties()).then(invocationOnMock -> new HashSet<>());

        TranslationContext context = Mockito.mock(TranslationContext.class);
        when(context.getOnt()).thenAnswer(invocationOnMock -> new Ontology.Accessor(ontology));

        EntityFilterOpTranslationStrategy strategy = new EntityFilterOpTranslationStrategy(EntityTranslationOptions.none);
        GraphTraversal actualTraversal = strategy.translate(__.start(), new PlanWithCost<>(plan, null), plan.getOps().get(3), context);
        GraphTraversal expectedTraversal = __.start()
                .outE(GlobalConstants.Labels.PROMISE_FILTER)
                .has(GlobalConstants.HasKeys.CONSTRAINT, Constraint.by(__.start().has(T.label, P.eq("BlackDragon"))))
                .otherV().as("B");

        Assert.assertEquals(expectedTraversal, actualTraversal);
    }

    @Test
    public void test_entity1_rel2_entity3_concrete_filter9() {
        AsgQuery query = simpleQuery3("name", "ontName");
        Plan plan = new Plan(
                new EntityOp(AsgQueryUtil.<EEntityBase>element(query, 1).get()),
                new RelationOp(AsgQueryUtil.<Rel>element(query, 2).get()),
                new EntityOp(AsgQueryUtil.<EEntityBase>element(query, 3).get()),
                new EntityFilterOp(AsgQueryUtil.<EPropGroup>element(query, 9).get())
        );

        Ontology ontology = Mockito.mock(Ontology.class);
        when(ontology.getEntityTypes()).thenAnswer(invocationOnMock ->
                {
                    ArrayList<EntityType> entityTypes = new ArrayList<>();
                    entityTypes.add(EntityType.Builder.get()
                            .withEType("2").withName("Person").build());
                    return entityTypes;
                }
        );
        when(ontology.getProperties()).then(invocationOnMock -> {
            Property nameProperty = new Property();
            nameProperty.setpType("1");
            nameProperty.setName("name");
            nameProperty.setType("string");

            Property ageProperty = new Property();
            ageProperty.setpType("2");
            ageProperty.setName("age");
            ageProperty.setType("int");

            return new HashSet<>(Arrays.asList(nameProperty, ageProperty));
        });

        TranslationContext context = Mockito.mock(TranslationContext.class);
        when(context.getOnt()).thenAnswer(invocationOnMock -> new Ontology.Accessor(ontology));

        EntityFilterOpTranslationStrategy strategy = new EntityFilterOpTranslationStrategy(EntityTranslationOptions.none);

        GraphTraversal actualTraversal = strategy.translate(__.start(), new PlanWithCost<>(plan, null), plan.getOps().get(3), context);
/*
        GraphTraversal expectedTraversal = __.start()
                .outE(GlobalConstants.Labels.PROMISE_FILTER)
                .has(GlobalConstants.HasKeys.CONSTRAINT,
                        Constraint.by(__.start().and(
                                __.start().has("~id", "12345678").and(
                                        __.start().has("name", "value1"),
                                        __.start().has("age", 30)))))
                .otherV().as("B");
*/

        // a concrete entity is its id and its type (Person 22 is not Dragon 22)
        Assert.assertEquals("[VertexStep(OUT,[promiseFilter],edge), HasStep([constraint.eq(Constraint.by([AndStep([[AndStep([[HasStep([~id.eq(12345678)])], [HasStep([~label.eq(Person)])]])], [AndStep([[HasStep([name.eq(value1)])], [HasStep([age.eq(30)])]])]])]))]), EdgeOtherVertexStep@[B]]", actualTraversal.toString());
    }


    /** F16: a knn on the start node sizes the scoring start search to k; with a LIMIT, the smaller of the two */
    @Test
    public void testKnnOnTheStartNodeSetsTheScoreOrderToK() {
        EPropGroup knn = new EPropGroup(9, all, new EProp(10, "embedding", of(com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.knn,
                com.yangdb.fuse.model.query.properties.constraint.KnnValue.of(Arrays.asList(1f, 0f), 5))),
                new EProp(11, "name", of(eq, "x")));
        Assert.assertEquals(java.util.Optional.of(5L), EntityFilterOpTranslationStrategy.scoreOrder(context(null), knn));
        Assert.assertEquals(java.util.Optional.of(5L), EntityFilterOpTranslationStrategy.scoreOrder(context(-1L), knn));
        Assert.assertEquals(java.util.Optional.of(3L), EntityFilterOpTranslationStrategy.scoreOrder(context(3L), knn));
        Assert.assertEquals(java.util.Optional.of(5L), EntityFilterOpTranslationStrategy.scoreOrder(context(50L), knn));
        EPropGroup plain = new EPropGroup(9, all, new EProp(11, "name", of(eq, "x")));
        Assert.assertEquals(java.util.Optional.empty(), EntityFilterOpTranslationStrategy.scoreOrder(context(null), plain));
        Assert.assertEquals(java.util.Optional.of(7L), EntityFilterOpTranslationStrategy.scoreOrder(context(7L), plain));
        // a knn inside an OR group is not a starting set
        EPropGroup some = new EPropGroup(9, com.yangdb.fuse.model.query.quant.QuantType.some, knn.getProps().get(0));
        Assert.assertEquals(java.util.Optional.empty(), EntityFilterOpTranslationStrategy.scoreOrder(context(null), some));
    }

    private static TranslationContext context(Long scoreOrder) {
        TranslationContext context = Mockito.mock(TranslationContext.class);
        when(context.getScoreOrder()).thenReturn(java.util.Optional.ofNullable(scoreOrder));
        return context;
    }
}
