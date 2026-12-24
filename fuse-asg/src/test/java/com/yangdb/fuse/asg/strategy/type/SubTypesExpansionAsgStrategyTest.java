package com.yangdb.fuse.asg.strategy.type;

import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.asgQuery.AsgStrategyContext;
import com.yangdb.fuse.model.ontology.EPair;
import com.yangdb.fuse.model.ontology.EntityType;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.ontology.RelationshipType;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.EConcrete;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.query.entity.EUntyped;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import com.yangdb.fuse.model.query.properties.constraint.ConstraintOp;
import com.yangdb.fuse.model.query.quant.QuantType;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.*;

/**
 * F47 on V1 queries: Animal over Dragon and Horse; Fire Dragon -> Dragon, Race Horse -> Horse, Chase Dragon -> Horse,
 * Eat Animal -> Guild (declared on the class only).
 */
public class SubTypesExpansionAsgStrategyTest {
    private static EntityType type(String name, String... parents) {
        return EntityType.Builder.get().withEType(name).withName(name).withParentType(Arrays.asList(parents)).build();
    }

    private static RelationshipType relation(String name, String a, String b) {
        return RelationshipType.Builder.get().withRType(name).withName(name).withEPair(new EPair(a, b)).build();
    }

    private static final Ontology ONTOLOGY = Ontology.OntologyBuilder.anOntology()
            .withEntityTypes(Arrays.asList(type("Animal"), type("Dragon", "Animal"), type("Horse", "Animal"), type("Guild")))
            .withRelationshipTypes(Arrays.asList(relation("Fire", "Dragon", "Dragon"), relation("Race", "Horse", "Horse"),
                    relation("Chase", "Dragon", "Horse"), relation("Eat", "Animal", "Guild")))
            .build();

    private static AsgQuery expand(AsgQuery query) {
        new SubTypesExpansionAsgStrategy().apply(query, new AsgStrategyContext(new Ontology.Accessor(ONTOLOGY)));
        return query;
    }

    private static EBase element(AsgQuery query, int eNum) {
        return AsgQueryUtil.element$(query, eNum).geteBase();
    }

    private static void assertTypes(EBase node, String... types) {
        Assert.assertEquals(new HashSet<>(Arrays.asList(types)), ((EUntyped) node).getvTypes());
    }

    @Test
    public void testAnExpandedNodeKeepsItsNumberTagAndNeighbours() {
        AsgQuery query = expand(AsgQuery.Builder.start("q", "o").next(typed(1, "Animal", "a"))
                .next(ePropGroup(2)).build());
        AsgEBase<EBase> node = AsgQueryUtil.element$(query, 1);
        assertTypes(node.geteBase(), "Animal", "Dragon", "Horse");
        Assert.assertEquals("a", ((EUntyped) node.geteBase()).geteTag());
        Assert.assertEquals(1, node.getNext().size());
        Assert.assertEquals(1, node.getParents().size());
    }

    @Test
    public void testAConcreteNodeIsNotExpanded() {
        AsgQuery query = expand(AsgQuery.Builder.start("q", "o").next(concrete(1, "7", "Animal", "n", "a")).build());
        Assert.assertEquals(EConcrete.class, element(query, 1).getClass());
        Assert.assertEquals("Animal", ((EConcrete) element(query, 1)).geteType());
    }

    @Test
    public void testListedAndExcludedTypesOfAnUntypedNodeAreExpanded() {
        AsgQuery query = expand(AsgQuery.Builder.start("q", "o")
                .next(unTyped(1, "a", Arrays.asList("Animal", "Guild"), Collections.emptyList())).build());
        assertTypes(element(query, 1), "Animal", "Dragon", "Horse", "Guild");

        query = expand(AsgQuery.Builder.start("q", "o")
                .next(unTyped(1, "a", Collections.emptyList(), Collections.singletonList("Animal"))).build());
        assertTypes(element(query, 1));
        Assert.assertEquals(new HashSet<>(Arrays.asList("Animal", "Dragon", "Horse")), ((EUntyped) element(query, 1)).getNvTypes());
    }

    @Test
    public void testExcludingAClassAboveEveryTypeIsRefused() {
        try {
            expand(AsgQuery.Builder.start("q", "o").next(unTyped(1, "a", Collections.emptyList(), Arrays.asList("Animal", "Guild"))).build());
            Assert.fail("no type is left, and the search would read all of them");
        } catch (FuseError.FuseErrorException e) {
            Assert.assertEquals("No entity type left", e.getError().getErrorCode());
        }
    }

    @Test
    public void testARepeatedTypeInAConditionIsExpanded() {
        AsgQuery query = expand(AsgQuery.Builder.start("q", "o").next(unTyped(1, "a"))
                .next(ePropGroup(2, EProp.of(3, "type", Constraint.of(ConstraintOp.inSet, Arrays.asList("Animal", "Animal", "Animal")))))
                .build());
        Assert.assertEquals(Arrays.asList("Animal", "Dragon", "Horse"), ((EPropGroup) element(query, 2)).getProps().get(0).getCon().getExpr());
    }

    @Test
    public void testListedTypesWithoutSubTypesStayAsWritten() {
        // the relationship can't connect Horse: the validator refuses the query, as before
        AsgQuery query = expand(AsgQuery.Builder.start("q", "o").next(unTyped(1, "a", Arrays.asList("Dragon", "Horse")))
                .next(rel(2, "Fire", Rel.Direction.R)).next(typed(3, "Dragon")).build());
        assertTypes(element(query, 1), "Dragon", "Horse");
    }

    @Test
    public void testAPairDeclaredOnTheClassHoldsForTheClassOnly() {
        AsgQuery query = expand(AsgQuery.Builder.start("q", "o").next(typed(1, "Animal", "a"))
                .next(rel(2, "Eat", Rel.Direction.R)).next(typed(3, "Guild")).build());
        Assert.assertEquals("Animal", ((ETyped) element(query, 1)).geteType());
    }

    @Test
    public void testAnUndirectedRelationshipConnectsTheTypesOfEitherSide() {
        AsgQuery query = expand(AsgQuery.Builder.start("q", "o").next(typed(1, "Animal", "a"))
                .next(rel(2, "Chase", Rel.Direction.RL)).next(typed(3, "Animal", "b")).build());
        assertTypes(element(query, 1), "Dragon", "Horse");
        assertTypes(element(query, 3), "Dragon", "Horse");
    }

    @Test
    public void testABackwardRelationshipReadsThePairFromItsOtherSide() {
        AsgQuery query = expand(AsgQuery.Builder.start("q", "o").next(typed(1, "Animal", "a"))
                .next(rel(2, "Chase", Rel.Direction.L)).next(typed(3, "Animal", "b")).build());
        Assert.assertEquals("Horse", ((ETyped) element(query, 1)).geteType());
        Assert.assertEquals("Dragon", ((ETyped) element(query, 3)).geteType());
    }

    @Test
    public void testAllBranchesNarrowTheNodeAndAnyBranchIsEnough() {
        for (QuantType quant : Arrays.asList(QuantType.all, QuantType.some)) {
            AsgQuery query = expand(AsgQuery.Builder.start("q", "o").next(typed(1, "Animal", "a")).next(quant1(2, quant))
                    .in(rel(3, "Fire", Rel.Direction.R).next(typed(4, "Dragon")),
                            rel(5, "Chase", Rel.Direction.R).next(typed(6, "Horse")),
                            rel(7, quant == QuantType.all ? "Fire" : "Race", Rel.Direction.R).next(typed(8, "Animal", "c"))).build());
            if (quant == QuantType.all) {
                Assert.assertEquals("Dragon", ((ETyped) element(query, 1)).geteType());
            } else {
                assertTypes(element(query, 1), "Dragon", "Horse");
            }
        }
    }

    @Test
    public void testATypeConditionNamesTheSubTypesAndLeavesTheGivenConstraintAlone() {
        Constraint is = Constraint.of(ConstraintOp.eq, "Animal");
        Constraint isNot = Constraint.of(ConstraintOp.ne, "Animal");
        Constraint leaf = Constraint.of(ConstraintOp.eq, "Dragon");
        Constraint name = Constraint.of(ConstraintOp.eq, "Animal");
        AsgQuery query = expand(AsgQuery.Builder.start("q", "o").next(unTyped(1, "a"))
                .next(ePropGroup(2, EProp.of(3, "type", is), EProp.of(4, "type", isNot), EProp.of(5, "type", leaf),
                        EProp.of(6, "name", name))).build());
        EPropGroup group = (EPropGroup) element(query, 2);
        Assert.assertEquals(Constraint.of(ConstraintOp.inSet, Arrays.asList("Animal", "Dragon", "Horse")), group.getProps().get(0).getCon());
        Assert.assertEquals(Constraint.of(ConstraintOp.notInSet, Arrays.asList("Animal", "Dragon", "Horse")), group.getProps().get(1).getCon());
        Assert.assertSame(leaf, group.getProps().get(2).getCon());
        Assert.assertSame("not a type condition", name, group.getProps().get(3).getCon());
        Assert.assertEquals("the query's own constraint", "Animal", is.getExpr());
    }
}
