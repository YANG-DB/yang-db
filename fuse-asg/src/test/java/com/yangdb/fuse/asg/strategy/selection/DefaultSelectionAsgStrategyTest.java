package com.yangdb.fuse.asg.strategy.selection;

import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.model.OntologyTestUtils;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.asgQuery.AsgStrategyContext;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.properties.RelProp;
import com.yangdb.fuse.model.query.properties.projection.IdentityProjection;
import javaslang.collection.Stream;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.util.Collection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.Date;
import java.util.Optional;

import static com.yangdb.fuse.model.OntologyTestUtils.*;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.*;
import static com.yangdb.fuse.model.query.Rel.Direction.R;
import static com.yangdb.fuse.model.query.properties.constraint.Constraint.of;
import static com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.eq;

public class DefaultSelectionAsgStrategyTest {
    private Ontology ontology;

    @Before
    public void setUp() throws Exception {
        ontology = OntologyTestUtils.createDragonsOntologyLong();
    }

    @Test
    public void testSelectionForTypedEntity() {
        AsgQuery query = AsgQuery.Builder.start("Q1", "Dragons")
                .next(typed(1, OntologyTestUtils.PERSON.type))
                .next(ePropGroup(10, EProp.of(11, FIRST_NAME.type, of(eq, "Moshe"))))
                .next(rel(2, OntologyTestUtils.OWN.getrType(), R).below(relProp(20,RelProp.of(10, START_DATE.type, of(eq, new Date())))))
                .next(concrete(3, "HorseWithNoName", OntologyTestUtils.HORSE.type,"display","eTag"))
                .next(ePropGroup(12, EProp.of(13, NAME.type, of(eq, "bubu"))))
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
        Optional<AsgEBase<EPropGroup>> ePropGroupAsgEBase = AsgQueryUtil.element(query, 10);
        Assert.assertTrue(ePropGroupAsgEBase.isPresent());
        for (Property prop : PERSON.propertyList) {

            Assert.assertFalse(Stream.ofAll(ePropGroupAsgEBase.get().geteBase().getProps()).find(rp -> rp.getpType().equals(prop.type) && rp.getProj() instanceof IdentityProjection).isEmpty());

        }
    }

    @Test
    public void testNoSelectionForTypedEntityWithProj() {
        AsgQuery query = AsgQuery.Builder.start("Q1", "Dragons")
                .next(typed(1, OntologyTestUtils.PERSON.type))
                .next(ePropGroup(10, EProp.of(11, FIRST_NAME.type, of(eq, "Moshe")), EProp.of(100, "firstName", new IdentityProjection())))
                .next(rel(2, OntologyTestUtils.OWN.getrType(), R).below(relProp(20,RelProp.of(10, START_DATE.type, of(eq, new Date())))))
                .next(concrete(3, "HorseWithNoName", OntologyTestUtils.HORSE.type,"display","eTag"))
                .next(ePropGroup(12, EProp.of(13, NAME.type, of(eq, "bubu"))))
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
        Optional<AsgEBase<EPropGroup>> ePropGroupAsgEBase = AsgQueryUtil.element(query, 10);
        Assert.assertTrue(ePropGroupAsgEBase.isPresent());
        Assert.assertEquals(2, ePropGroupAsgEBase.get().geteBase().getProps().size());
    }

    // 7.11b: a selective RETURN decides what is fetched

    private AsgQuery personOwnsHorse() {
        return AsgQuery.Builder.start("Q1", "Dragons")
                .next(typed(1, OntologyTestUtils.PERSON.type, "p"))
                .next(ePropGroup(10, EProp.of(11, FIRST_NAME.type, of(eq, "Moshe"))))
                .next(rel(2, OntologyTestUtils.OWN.getrType(), R).below(relProp(20, RelProp.of(10, START_DATE.type, of(eq, new Date())))))
                .next(typed(3, OntologyTestUtils.HORSE.type, "h"))
                .next(ePropGroup(12, EProp.of(13, NAME.type, of(eq, "bubu"))))
                .build();
    }

    private OntologyProvider provider() {
        return new OntologyProvider() {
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
    }

    private static Set<String> projected(AsgQuery query, int num) {
        Optional<AsgEBase<EPropGroup>> group = AsgQueryUtil.element(query, num);
        return Stream.ofAll(group.get().geteBase().getProps())
                .filter(p -> p.getProj() instanceof IdentityProjection)
                .map(EProp::getpType).toJavaSet();
    }

    private static String tagOf(AsgQuery query, int num) {
        Optional<AsgEBase<ETyped>> e = AsgQueryUtil.element(query, num);
        return e.get().geteBase().geteTag();
    }

    private static int filters(AsgQuery query, int num) {
        Optional<AsgEBase<EPropGroup>> group = AsgQueryUtil.element(query, num);
        return Stream.ofAll(group.get().geteBase().getProps()).filter(p -> p.getProj() == null).size();
    }

    @Test
    public void testReturnedPropertyIsTheOnlyOneFetchedAndUnreturnedFetchesNone() {
        AsgQuery query = personOwnsHorse();
        String horseTag = tagOf(query, 3);
        query.getReturnSpec().put(horseTag, new ArrayList<>(Collections.singletonList("name")));

        new DefaultSelectionAsgStrategy(provider()).apply(query, new AsgStrategyContext(new Ontology.Accessor(ontology)));

        Assert.assertEquals(Collections.singleton(NAME.type), projected(query, 12));
        Assert.assertEquals("the person is matched, not fetched", Collections.emptySet(), projected(query, 10));
        // filters stay where they were
        Assert.assertEquals(1, filters(query, 10));
        Assert.assertEquals(1, filters(query, 12));
    }

    @Test
    public void testReturnedWholeVariableGetsEveryProperty() {
        AsgQuery query = personOwnsHorse();
        String personTag = tagOf(query, 1);
        query.getReturnSpec().put(personTag, new ArrayList<>());

        new DefaultSelectionAsgStrategy(provider()).apply(query, new AsgStrategyContext(new Ontology.Accessor(ontology)));

        for (Property prop : PERSON.propertyList) {
            Assert.assertTrue(projected(query, 10).contains(prop.type));
        }
        Assert.assertEquals(Collections.emptySet(), projected(query, 12));
    }

    @Test
    public void testNoSpecFetchesEveryPropertyOfEveryElementAsBefore() {
        AsgQuery query = personOwnsHorse();
        Assert.assertTrue(query.getReturnSpec().isEmpty());

        new DefaultSelectionAsgStrategy(provider()).apply(query, new AsgStrategyContext(new Ontology.Accessor(ontology)));

        for (Property prop : PERSON.propertyList) {
            Assert.assertTrue(projected(query, 10).contains(prop.type));
        }
        for (Property prop : HORSE.propertyList) {
            Assert.assertTrue(projected(query, 12).contains(prop.type));
        }
    }
}
