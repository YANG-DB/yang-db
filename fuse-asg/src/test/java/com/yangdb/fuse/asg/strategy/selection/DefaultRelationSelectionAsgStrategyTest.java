package com.yangdb.fuse.asg.strategy.selection;

import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.model.OntologyTestUtils;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.asgQuery.AsgStrategyContext;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.query.properties.RelProp;
import com.yangdb.fuse.model.query.properties.RelPropGroup;
import com.yangdb.fuse.model.query.properties.projection.IdentityProjection;
import javaslang.collection.Stream;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Ignore;
import org.junit.Test;

import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.Optional;

import static com.yangdb.fuse.model.OntologyTestUtils.FIRST_NAME;
import static com.yangdb.fuse.model.OntologyTestUtils.NAME;
import static com.yangdb.fuse.model.OntologyTestUtils.START_DATE;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.*;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.concrete;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.ePropGroup;
import static com.yangdb.fuse.model.query.Rel.Direction.R;
import static com.yangdb.fuse.model.query.properties.constraint.Constraint.of;
import static com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.eq;

public class DefaultRelationSelectionAsgStrategyTest {
    private Ontology ontology;

    @Before
    public void setUp() throws Exception {
        ontology = OntologyTestUtils.createDragonsOntologyLong();
    }

//    @Test //todo FIXME
    @Ignore("FIXME: 22/06/2021")
   public void FIXME_testSelectionForRel() {
        AsgQuery query = AsgQuery.Builder.start("Q1", "Dragons")
                .next(typed(1, OntologyTestUtils.PERSON.type))
                .next(AsgQuery.Builder.ePropGroup(10, EProp.of(11, FIRST_NAME.type, of(eq, "Moshe"))))
                .next(rel(2, OntologyTestUtils.OWN.getrType(), R).below(relProp(20,RelProp.of(10, START_DATE.type, of(eq, new Date())))))
                .next(concrete(3, "HorseWithNoName", OntologyTestUtils.HORSE.type,"display","eTag"))
                .next(AsgQuery.Builder.ePropGroup(12, EProp.of(13, NAME.type, of(eq, "bubu"))))
                .build();

        DefaultRelationSelectionAsgStrategy selectionAsgStrategy = new DefaultRelationSelectionAsgStrategy(new OntologyProvider() {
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
        });

        selectionAsgStrategy.apply(query, new AsgStrategyContext(new Ontology.Accessor(ontology)));
        Optional<AsgEBase<RelPropGroup>> relPropGroup = AsgQueryUtil.element(query, 20);
        Assert.assertTrue(relPropGroup.isPresent());
        for (String prop : OntologyTestUtils.OWN.getProperties()) {

            Assert.assertFalse(Stream.ofAll(relPropGroup.get().geteBase().getProps()).find(rp -> rp.getpType().equals(prop) && rp.getProj() instanceof IdentityProjection).isEmpty());

        }
    }

    @Test
    public void testNoSelectionForRelationWithProj() {
        AsgQuery query = AsgQuery.Builder.start("Q1", "Dragons")
                .next(typed(1, OntologyTestUtils.PERSON.type))
                .next(AsgQuery.Builder.ePropGroup(10, EProp.of(11, FIRST_NAME.type, of(eq, "Moshe"))))
                .next(rel(2, OntologyTestUtils.OWN.getrType(), R).below(relProp(20,RelProp.of(10, START_DATE.type, of(eq, new Date())),
                        RelProp.of(100, "startDate", new IdentityProjection()))))
                .next(concrete(3, "HorseWithNoName", OntologyTestUtils.HORSE.type,"display","eTag"))
                .next(AsgQuery.Builder.ePropGroup(12, EProp.of(13, NAME.type, of(eq, "bubu"))))
                .build();

        DefaultSelectionAsgStrategy selectionAsgStrategy = new DefaultSelectionAsgStrategy(new OntologyProvider() {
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
        });

        selectionAsgStrategy.apply(query, new AsgStrategyContext(new Ontology.Accessor(ontology)));
        Optional<AsgEBase<RelPropGroup>> relPropAsgEBase = AsgQueryUtil.element(query, 20);
        Assert.assertTrue(relPropAsgEBase.isPresent());
        Assert.assertEquals(2, relPropAsgEBase.get().geteBase().getProps().size());
    }

    // 7.11b: a selective RETURN decides what is fetched for a relationship

    private AsgQuery personOwnsHorse() {
        return AsgQuery.Builder.start("Q1", "Dragons")
                .next(typed(1, OntologyTestUtils.PERSON.type, "p"))
                .next(AsgQuery.Builder.ePropGroup(10, EProp.of(11, FIRST_NAME.type, of(eq, "Moshe"))))
                .next(rel(2, OntologyTestUtils.OWN.getrType(), R).below(relProp(20, RelProp.of(10, START_DATE.type, of(eq, new Date())))))
                .next(typed(3, OntologyTestUtils.HORSE.type, "h"))
                .next(AsgQuery.Builder.ePropGroup(12, EProp.of(13, NAME.type, of(eq, "bubu"))))
                .build();
    }

    private void apply(AsgQuery query) {
        new DefaultRelationSelectionAsgStrategy(new OntologyProvider() {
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
        }).apply(query, new AsgStrategyContext(new Ontology.Accessor(ontology)));
    }

    private static java.util.Set<String> projected(AsgQuery query) {
        Optional<AsgEBase<RelPropGroup>> group = AsgQueryUtil.element(query, 20);
        return Stream.ofAll(group.get().geteBase().getProps())
                .filter(p -> p.getProj() instanceof IdentityProjection).map(RelProp::getpType).toJavaSet();
    }

    private static String relTag(AsgQuery query) {
        Optional<AsgEBase<Rel>> rel = AsgQueryUtil.element(query, 2);
        return rel.get().geteBase().geteTag();
    }

    @Test
    public void testListedRelationshipPropertyIsTheOnlyOneFetched() {
        AsgQuery query = personOwnsHorse();
        query.getReturnSpec().put(relTag(query), new java.util.ArrayList<>(Collections.singletonList(START_DATE.type)));
        apply(query);
        Assert.assertEquals(Collections.singleton(START_DATE.type), projected(query));
    }

    @Test
    public void testUnreturnedRelationshipFetchesNoProperty() {
        AsgQuery query = personOwnsHorse();
        query.getReturnSpec().put("someOtherTag", new java.util.ArrayList<>());
        apply(query);
        Assert.assertTrue(projected(query).isEmpty());
        // the filter is still there
        Optional<AsgEBase<RelPropGroup>> group = AsgQueryUtil.element(query, 20);
        Assert.assertEquals(1, Stream.ofAll(group.get().geteBase().getProps()).filter(p -> p.getProj() == null).size());
    }

    @Test
    public void testABareCountFetchesNoRelationshipProperty() {
        AsgQuery query = personOwnsHorse();
        query.setAggregation(new com.yangdb.fuse.model.asgQuery.AsgAggregation());
        apply(query);
        Assert.assertTrue(projected(query).isEmpty());
    }

    @Test
    public void testWholeRelationshipAndNoSpecFetchEveryProperty() {
        AsgQuery whole = personOwnsHorse();
        whole.getReturnSpec().put(relTag(whole), new java.util.ArrayList<>());
        apply(whole);
        AsgQuery none = personOwnsHorse();
        apply(none);
        Assert.assertEquals(projected(none), projected(whole));
        Assert.assertTrue(projected(none).contains(START_DATE.type));
    }
}
