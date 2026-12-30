package com.yangdb.fuse.asg.strategy.schema;

import com.yangdb.fuse.asg.strategy.AsgStrategy;
import com.yangdb.fuse.asg.strategy.M2AsgStrategyRegistrar;
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgStrategyContext;
import com.yangdb.fuse.model.ontology.EntityType;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.ontology.OntologyFinalizer;
import com.yangdb.fuse.model.ontology.RelationshipType;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.properties.RelProp;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import com.yangdb.fuse.model.query.properties.constraint.ConstraintOp;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementConstraint;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementPropertySchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.*;
import static com.yangdb.fuse.model.query.quant.QuantType.all;
import static com.yangdb.fuse.model.query.quant.QuantType.some;

/**
 * KNOWN_ISSUES Q90: a range, prefix or text filter on an id runs where the documents hold the id in one known field, and is
 * refused elsewhere. Horse and Dragon are in the loader layout, Plane's ontology names another id field, Flight and Span are
 * existing indices with an id field each, Log is one that names the document {@code _id}, and Airport is Derived (no documents of its own).
 */
public class IdFilterValidationAsgStrategyTest {
    private static final List<ConstraintOp> WHOLE = Arrays.asList(ConstraintOp.eq, ConstraintOp.ne, ConstraintOp.inSet,
            ConstraintOp.notInSet, ConstraintOp.empty, ConstraintOp.notEmpty, ConstraintOp.match, ConstraintOp.query_string);
    private static final List<ConstraintOp> PARTIAL = Arrays.asList(ConstraintOp.lt, ConstraintOp.le, ConstraintOp.gt,
            ConstraintOp.ge, ConstraintOp.inRange, ConstraintOp.notInRange, ConstraintOp.startsWith, ConstraintOp.notStartsWith,
            ConstraintOp.endsWith, ConstraintOp.contains, ConstraintOp.like, ConstraintOp.likeAny,
            ConstraintOp.fuzzyEq);

    private IdFilterValidationAsgStrategy strategy;
    private Iterable<AsgStrategy> registered;
    private AsgStrategyContext context;

    @Before
    public void setup() {
        EntityType plane = entity("Plane");
        plane.setIdField(Collections.singletonList("tailNumber"));
        Ontology ontology = OntologyFinalizer.finalize(Ontology.OntologyBuilder.anOntology()
                .withEntityTypes(new ArrayList<>(Arrays.asList(entity("Horse"), entity("Dragon"), plane, entity("Flight"),
                        entity("Span"), entity("Airport"), entity("Log"))))
                .withRelationshipTypes(new ArrayList<>(Collections.singletonList(
                        RelationshipType.Builder.get().withRType("Own").withName("Own").build())))
                .withProperties(new HashSet<>())
                .build());
        GraphElementSchemaProvider schemas = new GraphElementSchemaProvider.Impl(Arrays.asList(schema("Horse", null),
                schema("Dragon", null), schema("Plane", null), schema("Flight", "FlightNum"), schema("Span", "spanId"),
                schema("Log", "_id")),
                Collections.emptyList());
        OntologyProvider ontologies = new OntologyProvider() {
            @Override
            public Optional<Ontology> get(String id) {
                return Optional.of(ontology);
            }

            @Override
            public Collection<Ontology> getAll() {
                return Collections.singleton(ontology);
            }

            @Override
            public Ontology add(Ontology added) {
                return added;
            }
        };
        strategy = new IdFilterValidationAsgStrategy(ontologies, ignored -> schemas);
        registered = new M2AsgStrategyRegistrar(ontologies, ignored -> schemas).register();
        context = new AsgStrategyContext(new Ontology.Accessor(ontology));
    }

    private static EntityType entity(String name) {
        return EntityType.Builder.get().withEType(name).withName(name).withProperties(new ArrayList<>()).build();
    }

    private static GraphVertexSchema schema(String type, String idField) {
        return new GraphVertexSchema.Impl(type, new GraphElementConstraint.Impl(__.start()), Optional.empty(), Optional.empty(),
                Collections.singletonList(new GraphElementPropertySchema.Impl("id", "string")), Optional.ofNullable(idField));
    }

    private static EProp id(ConstraintOp op) {
        return EProp.of(3, "id", Constraint.of(op, "1"));
    }

    private void apply(AsgEBase<?> node, AsgEBase<EPropGroup> filters) {
        strategy.apply(AsgQuery.Builder.start("query", "ont").next(node).next(quant1(2, all)).in(filters).build(), context);
    }

    private static void assertRefused(Runnable query, String... mentions) {
        try {
            query.run();
        } catch (FuseError.FuseErrorException e) {
            Assert.assertTrue("a caller's error", e.getError() instanceof FuseError.Refusal);
            for (String mention : mentions) {
                Assert.assertTrue(e.getError().getErrorDescription(), e.getError().getErrorDescription().contains(mention));
            }
            return;
        }
        Assert.fail("not refused");
    }

    @Test
    public void testEveryFilterRunsWhereTheIdHasOneField() {
        for (String type : Arrays.asList("Horse", "Flight", "Airport")) {
            WHOLE.forEach(op -> apply(typed(1, type, "A"), ePropGroup(3, id(op))));
            PARTIAL.forEach(op -> apply(typed(1, type, "A"), ePropGroup(3, id(op))));
        }
    }

    @Test
    public void testAPartialFilterIsRefusedWhenTheOntologyNamesAnotherIdField() {
        WHOLE.forEach(op -> apply(typed(1, "Plane", "A"), ePropGroup(3, id(op))));
        PARTIAL.forEach(op -> assertRefused(() -> apply(typed(1, "Plane", "A"), ePropGroup(3, id(op))), "'" + op + "'", "Plane"));
    }

    @Test
    public void testAPartialFilterIsRefusedWhenTheIdFieldIsTheDocumentId() {
        apply(typed(1, "Log", "A"), ePropGroup(3, id(ConstraintOp.eq)));
        assertRefused(() -> apply(typed(1, "Log", "A"), ePropGroup(3, id(ConstraintOp.ge))), "Log");
    }

    @Test
    public void testALikeAnyWithoutWildcardsIsAnEqualsWhenTheRegisteredStrategiesRun() {
        applyRegistered(Arrays.asList("1", "2"));
        assertRefused(() -> applyRegistered(Arrays.asList("1*", "2")), "Plane");
    }

    private void applyRegistered(List<String> values) {
        AsgQuery query = AsgQuery.Builder.start("query", "ont").next(typed(1, "Plane", "A")).next(quant1(2, all))
                .in(ePropGroup(3, EProp.of(3, "id", Constraint.of(ConstraintOp.likeAny, values)))).build();
        registered.forEach(registeredStrategy -> registeredStrategy.apply(query, context));
    }

    @Test
    public void testANodeOfSeveralTypesNeedsTheSameIdFieldInAllOfThem() {
        apply(unTyped(1, "A", Arrays.asList("Horse", "Dragon")), ePropGroup(3, id(ConstraintOp.ge)));
        apply(unTyped(1, "A", Arrays.asList("Horse", "Flight")), ePropGroup(3, id(ConstraintOp.eq)));
        apply(unTyped(1, "A", Arrays.asList("Airport", "Flight")), ePropGroup(3, id(ConstraintOp.ge)));
        assertRefused(() -> apply(unTyped(1, "A", Arrays.asList("Horse", "Flight")), ePropGroup(3, id(ConstraintOp.ge))), "Horse", "Flight");
        assertRefused(() -> apply(unTyped(1, "A", Arrays.asList("Span", "Flight")), ePropGroup(3, id(ConstraintOp.ge))), "Span", "Flight");
        assertRefused(() -> apply(unTyped(1, "A"), ePropGroup(3, id(ConstraintOp.startsWith))), "Horse", "Plane");
    }

    @Test
    public void testAFilterInsideAnOrGroupIsChecked() {
        assertRefused(() -> apply(typed(1, "Plane", "A"), ePropGroup(3, all, new EPropGroup(4, some,
                Collections.singletonList(id(ConstraintOp.startsWith)), Collections.emptyList()))), "startsWith");
    }

    @Test
    public void testAPartialFilterOnTheIdOfARelationshipIsRefused() {
        WHOLE.forEach(op -> strategy.apply(relationship(op), context));
        PARTIAL.forEach(op -> assertRefused(() -> strategy.apply(relationship(op), context), "relationship"));
    }

    private static AsgQuery relationship(ConstraintOp op) {
        return AsgQuery.Builder.start("query", "ont")
                .next(typed(1, "Horse", "A"))
                .next(rel(2, "Own", Rel.Direction.R).below(relProp(3, RelProp.of(3, "id", Constraint.of(op, "1")))))
                .next(typed(4, "Dragon", "B"))
                .build();
    }
}
