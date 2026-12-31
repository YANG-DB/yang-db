package com.yangdb.fuse.asg.strategy.schema;

/*-
 * #%L
 * fuse-dv-asg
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
import com.yangdb.fuse.executor.ontology.GraphElementSchemaProviderFactory;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.asgQuery.AsgStrategyContext;
import com.yangdb.fuse.model.ontology.BaseElement;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.ontology.OntologyFinalizer;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.query.entity.EUntyped;
import com.yangdb.fuse.model.query.properties.BaseProp;
import com.yangdb.fuse.model.query.properties.BasePropGroup;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.properties.RelPropGroup;
import com.yangdb.fuse.model.query.properties.constraint.ConstraintOp;
import com.yangdb.fuse.model.query.properties.constraint.WhereByConstraint;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.SchemaFields;
import javaslang.collection.Stream;

import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * KNOWN_ISSUES Q90: a range, prefix or text filter on {@code id} searches a document field, as OpenSearch refuses it on
 * the document {@code _id}. That is an existing index's {@code idField}, or the {@code id} the loaders write. Where the
 * searched documents have no such field in common the filter would silently find nothing, so the query is refused, as it
 * is on a relationship's id: the CSV loader stores {@code id} without the direction the document {@code _id} ends with.
 */
public class IdFilterValidationAsgStrategy implements AsgStrategy {
    private static final String ERROR = "Unsupported filter on id";
    /** the operators that work on the document {@code _id} */
    private static final Set<ConstraintOp> WHOLE_ID_OPS = EnumSet.of(ConstraintOp.eq, ConstraintOp.ne,
            ConstraintOp.inSet, ConstraintOp.notInSet, ConstraintOp.empty, ConstraintOp.notEmpty, ConstraintOp.match,
            ConstraintOp.notMatch, ConstraintOp.match_phrase, ConstraintOp.notMatchPhrase, ConstraintOp.query_string,
            ConstraintOp.notQueryString);

    //region Constructors
    public IdFilterValidationAsgStrategy(OntologyProvider ontologyProvider, GraphElementSchemaProviderFactory schemaProviderFactory) {
        this.ontologyProvider = ontologyProvider;
        this.schemaProviderFactory = schemaProviderFactory;
    }
    //endregion

    //region AsgStrategy Implementation
    @Override
    public void apply(AsgQuery query, AsgStrategyContext context) {
        Optional<Ontology> ontology = this.ontologyProvider.get(query.getOnt());
        if (!ontology.isPresent()) {
            return;
        }
        Ontology.Accessor ont = new Ontology.Accessor(ontology.get());

        AsgQueryUtil.elements(query, EPropGroup.class).forEach(group -> partialIdFilter(group.geteBase()).ifPresent(op ->
                AsgQueryUtil.<EPropGroup, EEntityBase>ancestor(group, EEntityBase.class).ifPresent(node -> {
                    List<String> types = types(node.geteBase(), ont);
                    if (!nodesHaveIdField(types, ont)) {
                        throw refusal(op, String.join(", ", types) + " is not supported: their documents don't all hold the id in "
                                + "the same field. Use =, <> or IN on id, give the node one type, or filter on the property the id is made of");
                    }
                })));
        AsgQueryUtil.elements(query, RelPropGroup.class).forEach(group -> partialIdFilter(group.geteBase()).ifPresent(op -> {
            throw refusal(op, "a relationship is not supported: its stored id field and its document id can differ. Use =, <> "
                    + "or IN on id, or filter on another property");
        }));
    }
    //endregion

    //region Private Methods
    /** the operator of the group's first filter that compares a part of the id or its order */
    private static Optional<ConstraintOp> partialIdFilter(BasePropGroup<? extends BaseProp, ?> group) {
        for (BaseProp prop : group.getProps()) {
            if (OntologyFinalizer.ID_FIELD_PTYPE.equals(prop.getpType()) && prop.getCon() != null
                    && !(prop.getCon() instanceof WhereByConstraint)
                    && prop.getCon().getOp() != null && !WHOLE_ID_OPS.contains(prop.getCon().getOp())) {
                return Optional.of(prop.getCon().getOp());
            }
        }
        for (Object child : group.getGroups()) {
            Optional<ConstraintOp> op = partialIdFilter((BasePropGroup<? extends BaseProp, ?>) child);
            if (op.isPresent()) {
                return op;
            }
        }
        return Optional.empty();
    }

    private static List<String> types(EEntityBase node, Ontology.Accessor ont) {
        if (node instanceof ETyped) {
            return Collections.singletonList(((ETyped) node).geteType());
        }
        EUntyped untyped = (EUntyped) node;
        return untyped.getvTypes().isEmpty() ?
                Stream.ofAll(ont.eTypes()).filter(type -> !untyped.getNvTypes().contains(type)).toJavaList() :
                Stream.ofAll(untyped.getvTypes()).toJavaList();
    }

    /** a Derived type has no schema: its ids are read from its relationships' target field, which takes every filter */
    private boolean nodesHaveIdField(List<String> types, Ontology.Accessor ont) {
        GraphElementSchemaProvider provider = this.schemaProviderFactory.get(ont.get());
        List<String> stored = Stream.ofAll(types).filter(type -> !Stream.ofAll(provider.getVertexSchemas(type)).isEmpty()).toJavaList();
        List<GraphVertexSchema> schemas = SchemaFields.vertexSchemas(provider, stored);
        return SchemaFields.idField(schemas).filter(field -> !field.equals(GlobalConstants._ID)).isPresent()
                || schemas.stream().noneMatch(schema -> schema.getIdField().isPresent()) && storedAsId(stored, ont);
    }

    /** the CSV loader writes the id under the name of the type's {@code idField}s in the ontology, by default {@code id} */
    private static boolean storedAsId(List<String> types, Ontology.Accessor ont) {
        return types.stream().allMatch(type -> ont.$element(type)
                .filter(element -> OntologyFinalizer.ID_FIELD_NAME.equals(BaseElement.idFieldName(element.getIdField())))
                .isPresent());
    }

    private static FuseError.FuseErrorException refusal(ConstraintOp op, String why) {
        return new FuseError.FuseErrorException(ERROR, new FuseError.Refusal(ERROR, "The filter '" + op + "' on the id of " + why));
    }
    //endregion

    //region Fields
    private OntologyProvider ontologyProvider;
    private GraphElementSchemaProviderFactory schemaProviderFactory;
    //endregion
}
