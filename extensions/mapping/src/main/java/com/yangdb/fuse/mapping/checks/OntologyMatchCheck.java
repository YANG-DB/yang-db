package com.yangdb.fuse.mapping.checks;

/*-
 * #%L
 * fuse-extension-mapping
 * %%
 * Copyright (C) 2016 - 2026 The YangDb Graph Database Project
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

import com.yangdb.fuse.mapping.spi.CheckContext;
import com.yangdb.fuse.mapping.spi.MappingCheck;
import com.yangdb.fuse.model.ontology.EntityType;
import com.yangdb.fuse.model.ontology.RelationshipType;
import com.yangdb.fuse.model.schema.Entity;
import com.yangdb.fuse.model.schema.Relation;

import java.util.*;
import java.util.stream.Collectors;

import static com.yangdb.fuse.mapping.spi.MappingCheck.CheckResult.Severity.*;

/**
 * The two documents describe the same types: every index provider type is in the ontology (ERROR: the engine would
 * not know it), every ontology type has a place in the index provider (WARNING: the engine would generate an index
 * for it), and every relationship's ends are entity types of the ontology (ERROR).
 */
public class OntologyMatchCheck implements MappingCheck {
    @Override
    public String name() {
        return "ontology-match";
    }

    @Override
    public String description() {
        return "the ontology and the index provider describe the same types";
    }

    @Override
    public List<CheckResult> check(CheckContext ctx) {
        List<CheckResult> out = new ArrayList<>();
        if (!Objects.equals(ctx.ontology().getOnt(), ctx.indexProvider().getOntology())) {
            out.add(ctx.finding(ERROR, "ontology", "the index provider is for " + ctx.indexProvider().getOntology()
                    + ", the ontology is " + ctx.ontology().getOnt()));
        }
        Set<String> entityTypes = ctx.ontology().getEntityTypes().stream().map(EntityType::geteType).collect(Collectors.toSet());
        Set<String> relationTypes = ctx.ontology().getRelationshipTypes().stream().map(RelationshipType::getrType).collect(Collectors.toSet());
        Set<String> providedEntities = new HashSet<>();
        for (Entity e : ctx.indexProvider().getEntities()) {
            providedEntities.add(e.getType());
            if (!entityTypes.contains(e.getType())) {
                out.add(ctx.finding(ERROR, "entity:" + e.getType(), e.getType() + " is in the index provider but not in the ontology"));
            }
        }
        Set<String> providedRelations = ctx.indexProvider().getRelations().stream().map(Relation::getType).collect(Collectors.toSet());
        providedRelations.stream().filter(r -> !relationTypes.contains(r)).forEach(r ->
                out.add(ctx.finding(ERROR, "relation:" + r, r + " is in the index provider but not in the ontology")));
        // a Field relationship from several source types: followed from its target through the first pair only (Q25)
        Set<String> fieldRelations = ctx.indexProvider().getRelations().stream().filter(r -> CheckContext.FIELD.equals(CheckContext.mapping(r)))
                .map(Relation::getType).collect(Collectors.toSet());
        for (RelationshipType r : ctx.ontology().getRelationshipTypes()) {
            Set<String> sources = r.getePairs().stream().map(p -> p.geteTypeA()).collect(Collectors.toCollection(TreeSet::new));
            if (fieldRelations.contains(r.getrType()) && sources.size() > 1) {
                out.add(ctx.finding(WARNING, "relation:" + r.getrType(), r.getrType() + " is stored in the documents of " + sources.size()
                        + " types (" + String.join(", ", sources) + "). A query that reaches it from its target end follows only the first "
                        + "(KNOWN_ISSUES Q25): make one relationship type per source type").fact("sources", new ArrayList<>(sources)));
            }
        }
        entityTypes.stream().filter(e -> !providedEntities.contains(e)).forEach(e ->
                out.add(ctx.finding(WARNING, "entity:" + e, e + " has no place in the index provider: the engine would generate an index for it")));
        relationTypes.stream().filter(r -> !providedRelations.contains(r)).forEach(r ->
                out.add(ctx.finding(WARNING, "relation:" + r, r + " has no place in the index provider: the engine would generate an index for it")));
        for (RelationshipType r : ctx.ontology().getRelationshipTypes()) {
            r.getePairs().forEach(p -> {
                for (String end : Arrays.asList(p.geteTypeA(), p.geteTypeB())) {
                    if (!entityTypes.contains(end)) {
                        out.add(ctx.finding(ERROR, "relation:" + r.getrType(), r.getrType() + " connects " + end + ", which is not an entity type"));
                    }
                }
            });
        }
        return out;
    }
}
