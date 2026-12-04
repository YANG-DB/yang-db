package com.yangdb.fuse.asg.strategy.selection;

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
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgStrategyContext;
import com.yangdb.fuse.model.ontology.EntityType;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.ontology.OntologyFinalizer;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.query.entity.EUntyped;
import com.yangdb.fuse.model.query.properties.CalculatedEProp;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.properties.projection.IdentityProjection;
import com.yangdb.fuse.model.query.quant.QuantType;
import javaslang.collection.Stream;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Created by Roman on 13/06/2017.
 *
 * Go over all EPropGroups - if no projection was requested - go over all existing entity's props and add them as default
 * - similar to "select * from entity type"
 */
public class DefaultSelectionAsgStrategy implements AsgStrategy {
    //region Constructors
    public DefaultSelectionAsgStrategy(OntologyProvider ontologyProvider) {
        this.ontologyProvider = ontologyProvider;
        this.nonSelectablePTypes = Stream.of(OntologyFinalizer.ID_FIELD_PTYPE, OntologyFinalizer.TYPE_FIELD_PTYPE)
                .toJavaSet();
    }
    //endregion

    //region AsgStrategy Implementation
    @Override
    public void apply(AsgQuery query, AsgStrategyContext context) {
        Ontology.Accessor ont = new Ontology.Accessor(this.ontologyProvider.get(query.getOnt()).get());

        AsgQueryUtil.elements(query, EPropGroup.class).forEach(ePropGroupAsgEBase -> {
                    if (Stream.ofAll(ePropGroupAsgEBase.geteBase().getProps())
                            .filter(eProp -> !(eProp instanceof CalculatedEProp))
                            .filter(eProp -> eProp.getProj() != null)
                            .isEmpty()) {

                        Optional<AsgEBase<ETyped>> eTypedAsgEBase = AsgQueryUtil.ancestor(ePropGroupAsgEBase, ETyped.class);
                        List<EProp> projectionProps = Collections.emptyList();
                        // a selective RETURN (7.11b): the owner of this group decides what is fetched
                        final String ownerTag = ownerTag(ePropGroupAsgEBase);
                        final boolean selective = !query.getReturnSpec().isEmpty();
                        final List<String> returned = selective ? query.getReturnSpec().get(ownerTag) : null;
                        if (selective && returned == null) {
                            return; // not returned: no projected property, only the id is fetched
                        }

                         if (eTypedAsgEBase.isPresent()) {
                            projectionProps =
                                    Stream.ofAll(ont.$entity$(eTypedAsgEBase.get().geteBase().geteType()).getProperties())
                                    .filter(pType -> !this.nonSelectablePTypes.contains(pType))
                                    .filter(pType -> listed(ont, returned, pType))
                                    .map(pType -> new EProp(0, pType, new IdentityProjection()))
                                    .toJavaList();
                        } else {
                            Optional<AsgEBase<EUntyped>> eUntypedAsgEBase = AsgQueryUtil.ancestor(ePropGroupAsgEBase, EUntyped.class);
                            if (eUntypedAsgEBase.isPresent()) {
                                projectionProps =
                                        Stream.ofAll(ont.entities())
                                        .flatMap(EntityType::getProperties)
                                        .filter(pType -> !this.nonSelectablePTypes.contains(pType))
                                        .filter(pType -> listed(ont, returned, pType))
                                        .map(pType -> new EProp(0, pType, new IdentityProjection()))
                                        .toJavaList();
                            }
                        }

                        if (ePropGroupAsgEBase.geteBase().getQuantType().equals(QuantType.all)) {
                            ePropGroupAsgEBase.geteBase().getProps().addAll(projectionProps);
                        } else if (ePropGroupAsgEBase.geteBase().getQuantType().equals(QuantType.some)) {
                             EPropGroup clone = new EPropGroup(
                                     0,
                                     QuantType.some,
                                     ePropGroupAsgEBase.geteBase().getProps(),
                                     ePropGroupAsgEBase.geteBase().getGroups());

                             ePropGroupAsgEBase.geteBase().getProps().clear();
                             ePropGroupAsgEBase.geteBase().getGroups().clear();
                             ePropGroupAsgEBase.geteBase().setQuantType(QuantType.all);
                             ePropGroupAsgEBase.geteBase().getGroups().add(clone);
                             ePropGroupAsgEBase.geteBase().getProps().addAll(projectionProps);
                        }
                    }
                }
        );
    }
    //endregion

    /** the tag of the entity that owns a property group */
    private static String ownerTag(AsgEBase<EPropGroup> group) {
        Optional<AsgEBase<ETyped>> typed = AsgQueryUtil.ancestor(group, ETyped.class);
        if (typed.isPresent()) return typed.get().geteBase().geteTag();
        Optional<AsgEBase<EUntyped>> untyped = AsgQueryUtil.ancestor(group, EUntyped.class);
        return untyped.map(e -> e.geteBase().geteTag()).orElse(null);
    }

    /** is the property fetched: no list (no spec) or an empty one (whole element) means all of them */
    private static boolean listed(Ontology.Accessor ont, List<String> returned, String pType) {
        if (returned == null || returned.isEmpty()) return true;
        return returned.stream().anyMatch(name -> name.equals(pType) ||
                ont.property(name).map(p -> p.getpType().equals(pType)).orElse(false));
    }

    //region Fields
    private OntologyProvider ontologyProvider;
    private Set<String> nonSelectablePTypes;
    //endregion
}
