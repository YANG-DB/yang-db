package com.yangdb.fuse.asg.strategy.type;

/*-
 * #%L
 * fuse-asg
 * %%
 * Copyright (C) 2016 - 2019 The YangDb Graph Database Project
 * %%
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * 
 *      http://www.apache.org/licenses/LICENSE-2.0
 * 
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * #L%
 */

import com.yangdb.fuse.asg.strategy.AsgStrategy;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.asgQuery.AsgStrategyContext;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.ontology.OntologyFinalizer;
import com.yangdb.fuse.model.ontology.RelationshipType;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.query.entity.EUntyped;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import com.yangdb.fuse.model.query.properties.constraint.ConstraintOp;
import com.yangdb.fuse.model.query.quant.Quant1;
import com.yangdb.fuse.model.query.quant.QuantType;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import javaslang.collection.Stream;

import java.util.*;
import java.util.stream.Collectors;

/**
 * F47: a type in a pattern stands for itself and its subtypes ({@code EntityType.parentType}).
 * <ul>
 *   <li>A node typed with a class that has subtypes becomes a node of any of those types, the label union an
 *       {@link EUntyped} with {@code vTypes} already is. Types that the node's own relationships can't connect are left
 *       out, so the start search doesn't read them.</li>
 *   <li>A condition on the {@code type} property ({@code WHERE a:Animal}) names the subtypes too.</li>
 * </ul>
 * A class without subtypes, and an {@code EConcrete} node (one document of one type), stay as they are. It runs after
 * the properties are grouped and a condition's values are a list, and before the schema and selection strategies, which
 * read the types it writes.
 */
public class SubTypesExpansionAsgStrategy implements AsgStrategy {
    //region AsgStrategy Implementation
    @Override
    public void apply(AsgQuery query, AsgStrategyContext context) {
        Ontology.Accessor ont = context.getOntologyAccessor();
        AsgQueryUtil.elements(query, EEntityBase.class).forEach(node -> expandNode(ont, node));
        AsgQueryUtil.elements(query, EPropGroup.class).forEach(group -> expandTypeConditions(ont, group.geteBase()));
    }
    //endregion

    //region Private Methods
    private void expandNode(Ontology.Accessor ont, AsgEBase<EEntityBase> node) {
        EEntityBase entity = node.geteBase();
        if (entity instanceof EUntyped) {
            EUntyped untyped = (EUntyped) entity;
            if (untyped.getNvTypes() != null) {
                Set<String> excluded = subTypes(ont, untyped.getNvTypes());
                if (excluded.size() > untyped.getNvTypes().size() && excluded.containsAll(Stream.ofAll(ont.eTypes()).toJavaSet())) {
                    // with no type left the search would read all of them
                    throw new FuseError.FuseErrorException(new FuseError.Refusal("No entity type left",
                            "nvTypes " + untyped.getNvTypes() + " and their subtypes are every entity type of the ontology"));
                }
                untyped.setNvTypes(excluded);
            }
            Set<String> types = untyped.getvTypes() == null ? Collections.emptySet() : subTypes(ont, untyped.getvTypes());
            if (!types.isEmpty() && types.size() > untyped.getvTypes().size()) {
                Set<String> connected = connected(ont, node, types);
                // nothing connects: the validator refuses the query, naming the types as written
                untyped.setvTypes(connected.isEmpty() ? untyped.getvTypes() : connected);
            }
        } else if (entity.getClass() == ETyped.class) {
            Set<String> types = ont.subTypes(((ETyped) entity).geteType());
            Set<String> connected = types.size() == 1 ? types : connected(ont, node, types);
            if (types.size() > 1 && connected.size() == 1) {
                node.seteBase(new ETyped(entity.geteNum(), entity.geteTag(), connected.iterator().next(),
                        entity.getNext(), entity.getB()));
            } else if (connected.size() > 1) {
                node.seteBase(new EUntyped(entity.geteNum(), entity.geteTag(), connected, Collections.emptySet(),
                        entity.getNext(), entity.getB()));
            }
        }
    }

    private static Set<String> subTypes(Ontology.Accessor ont, Collection<String> types) {
        return types.stream().flatMap(type -> ont.subTypes(type).stream()).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** the types that every relationship the node must have can connect */
    private static Set<String> connected(Ontology.Accessor ont, AsgEBase<? extends EBase> node, Set<String> types) {
        Set<String> connected = types;
        for (AsgEBase<? extends EBase> next : node.getNext()) {
            connected = connectedBy(ont, next, connected);
        }
        Optional<AsgEBase<Rel>> incoming = AsgQueryUtil.adjacentAncestor(node, Rel.class);
        if (incoming.isPresent()) {
            connected = ofSide(ont, incoming.get().geteBase(), Rel.Direction.L, connected);
        }
        return connected;
    }

    private static Set<String> connectedBy(Ontology.Accessor ont, AsgEBase<? extends EBase> next, Set<String> types) {
        if (next.geteBase() instanceof Rel) {
            return ofSide(ont, (Rel) next.geteBase(), Rel.Direction.R, types);
        }
        if (!(next.geteBase() instanceof Quant1)) {
            return types;
        }
        if (((Quant1) next.geteBase()).getqType() == QuantType.all) {
            Set<String> connected = types;
            for (AsgEBase<? extends EBase> child : next.getNext()) {
                connected = connectedBy(ont, child, connected);
            }
            return connected;
        }
        // any branch is enough
        Set<String> ofBranches = next.getNext().stream()
                .flatMap(child -> connectedBy(ont, child, types).stream())
                .collect(Collectors.toSet());
        return types.stream().filter(ofBranches::contains).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** the types on the relationship's first side when it points in the given direction, else on its second; undirected: on either */
    private static Set<String> ofSide(Ontology.Accessor ont, Rel rel, Rel.Direction firstSide, Set<String> types) {
        Optional<RelationshipType> relation = ont.$relation(rel.getrType());
        boolean undirected = rel.getDir() == Rel.Direction.RL;
        return types.stream()
                .filter(type -> relation.isPresent()
                        && ((undirected || rel.getDir() == firstSide) && relation.get().hasSideA(type)
                        || (undirected || rel.getDir() != firstSide) && relation.get().hasSideB(type)))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private void expandTypeConditions(Ontology.Accessor ont, EPropGroup group) {
        group.getProps().stream()
                .filter(prop -> OntologyFinalizer.TYPE_FIELD_PTYPE.equals(prop.getpType()) && prop.getCon() != null)
                .filter(prop -> SET_OPS.containsKey(prop.getCon().getOp()))
                .forEach(prop -> expandTypeCondition(ont, prop));
        group.getGroups().forEach(child -> expandTypeConditions(ont, child));
    }

    private static void expandTypeCondition(Ontology.Accessor ont, EProp prop) {
        Constraint con = prop.getCon();
        List<?> values = con.getExpr() instanceof List ? (List<?>) con.getExpr() : Collections.singletonList(con.getExpr());
        List<Object> expanded = values.stream()
                .flatMap(value -> value instanceof String ? ont.subTypes((String) value).stream() : java.util.stream.Stream.of(value))
                .distinct().collect(Collectors.toList());
        if (!values.containsAll(expanded)) {
            Constraint anyOf = con.clone();
            anyOf.setOp(SET_OPS.get(con.getOp()));
            anyOf.setExpr(expanded);
            prop.setCon(anyOf);
        }
    }
    //endregion

    //region Fields
    /** the conditions a type is compared with, and the same condition over several types */
    private static final Map<ConstraintOp, ConstraintOp> SET_OPS = new EnumMap<>(ConstraintOp.class);

    static {
        SET_OPS.put(ConstraintOp.eq, ConstraintOp.inSet);
        SET_OPS.put(ConstraintOp.inSet, ConstraintOp.inSet);
        SET_OPS.put(ConstraintOp.ne, ConstraintOp.notInSet);
        SET_OPS.put(ConstraintOp.notInSet, ConstraintOp.notInSet);
    }
    //endregion
}
