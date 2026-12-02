package com.yangdb.fuse.asg.strategy.schema;

import com.yangdb.fuse.asg.strategy.AsgStrategy;
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.executor.ontology.GraphElementSchemaProviderFactory;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgStrategyContext;
import com.yangdb.fuse.model.ontology.EntityType;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.ontology.Property;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import com.yangdb.fuse.model.query.properties.constraint.ConstraintOp;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.properties.SchematicEProp;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementConstraint;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementPropertySchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Optional;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.*;
import static com.yangdb.fuse.model.query.quant.QuantType.all;

/**
 * KNOWN_ISSUES Q27-Q29: the string operators compare the whole value, so they move to the exact (keyword) field like
 * eq does, and stay on the property's own field when it has none.
 */
public class ExactConstraintTransformationStringOpsTest {
    //region Setup
    @BeforeClass
    public static void setup() {
        Ontology ontology = Ontology.OntologyBuilder.anOntology()
                .withEntityTypes(Collections.singletonList(
                        EntityType.Builder.get().withEType("Person").withName("Person").withProperties(
                                Arrays.asList("name", "bio")).build()))
                .withProperties(new java.util.HashSet<>(Arrays.asList(
                        Property.Builder.get().withPType("name").withName("name").withType("string").build(),
                        Property.Builder.get().withPType("bio").withName("bio").withType("string").build())))
                .build();

        OntologyProvider ontologyProvider = new OntologyProvider() {
            @Override
            public Optional<Ontology> get(String id) {
                return Optional.of(ontology);
            }

            @Override
            public Collection<Ontology> getAll() {
                return Collections.singleton(ontology);
            }

            @Override
            public Ontology add(Ontology ontology) {
                return ontology;
             }
        };

        GraphElementSchemaProvider schemaProvider = new GraphElementSchemaProvider.Impl(
                Collections.singletonList(
                        new GraphVertexSchema.Impl(
                                "Person",
                                new GraphElementConstraint.Impl(__.start()),
                                Optional.empty(),
                                Optional.empty(),
                                Arrays.asList(
                                        new GraphElementPropertySchema.Impl("name", "string", Arrays.asList(
                                                new GraphElementPropertySchema.ExactIndexingSchema.Impl("name.keyword"),
                                                new GraphElementPropertySchema.NgramsIndexingSchema.Impl("name.ngrams", 10)
                                        )),
                                        new GraphElementPropertySchema.Impl("bio", "string", Collections.emptyList())
                                )
                        )
                ),
                Collections.emptyList());

        GraphElementSchemaProviderFactory schemaProviderFactory = ontology1 -> schemaProvider;

        asgStrategy = new ExactConstraintTransformationAsgStrategy(ontologyProvider, schemaProviderFactory);
        context = new AsgStrategyContext(new Ontology.Accessor(ontology));
    }
    //endregion

    //region Tests
    private EPropGroup apply(String pType, ConstraintOp op, Object expr) {
        AsgQuery asgQuery = AsgQuery.Builder.start("query1", "ont")
                .next(typed(1, "Person", "A"))
                .next(quant1(2, all))
                .in(ePropGroup(3, EProp.of(3, pType, Constraint.of(op, expr))))
                .build();
        asgStrategy.apply(asgQuery, context);
        return AsgQueryUtil.<EPropGroup>element(asgQuery, 3).get().geteBase();
    }

    @Test
    public void stringOperatorsMoveToTheExactField() {
        for (ConstraintOp op : Arrays.asList(ConstraintOp.startsWith, ConstraintOp.notStartsWith, ConstraintOp.endsWith,
                ConstraintOp.notEndsWith, ConstraintOp.contains, ConstraintOp.notContains)) {
            EPropGroup expected = new EPropGroup(3, Collections.singletonList(
                    new SchematicEProp(0, "name", "name.keyword", Constraint.of(op, "Ted"))));
            Assert.assertEquals(op.toString(), expected, apply("name", op, "Ted"));
        }
    }

    @Test
    public void aStringOperatorStaysWhenThereIsNoExactField() {
        EPropGroup actual = apply("bio", ConstraintOp.contains, "dragon");
        Assert.assertEquals(1, actual.getProps().size());
        Assert.assertFalse(actual.getProps().get(0) instanceof SchematicEProp);
        Assert.assertEquals(ConstraintOp.contains, actual.getProps().get(0).getCon().getOp());
    }

    @Test
    public void fullTextOperatorsStayOnTheAnalysedField() {
        for (ConstraintOp op : Arrays.asList(ConstraintOp.match, ConstraintOp.match_phrase, ConstraintOp.notMatch,
                ConstraintOp.fuzzyEq, ConstraintOp.query_string,
                ConstraintOp.notMatchPhrase, ConstraintOp.notQueryString, ConstraintOp.fuzzyNe)) {
            EPropGroup actual = apply("name", op, "ted");
            Assert.assertFalse(op.toString(), actual.getProps().get(0) instanceof SchematicEProp);
        }
    }
    //endregion

    //region Fields
    private static AsgStrategy asgStrategy;
    private static AsgStrategyContext context;
    //endregion
}
