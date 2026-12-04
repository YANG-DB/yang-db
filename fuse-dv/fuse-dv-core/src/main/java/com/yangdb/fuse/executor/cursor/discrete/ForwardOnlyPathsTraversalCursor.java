package com.yangdb.fuse.executor.cursor.discrete;

/*-
 * #%L
 * fuse-dv-core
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

import com.yangdb.fuse.dispatcher.cursor.Cursor;
import com.yangdb.fuse.dispatcher.cursor.CursorFactory;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.query.quant.Quant1;
import com.yangdb.fuse.model.query.quant.QuantType;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.GlobalConstants;
import org.apache.tinkerpop.gremlin.process.traversal.Path;
import org.apache.tinkerpop.gremlin.structure.Edge;
import org.unipop.structure.UniElement;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import java.util.stream.Collectors;

import static com.yangdb.fuse.model.results.AssignmentsQueryResult.Builder.instance;


public class ForwardOnlyPathsTraversalCursor extends PathsTraversalCursor {
    //region Factory
    public static class Factory implements CursorFactory {
        //region CursorFactory Implementation
        @Override
        public Cursor createCursor(Context context) {
            return new ForwardOnlyPathsTraversalCursor((TraversalCursorContext) context);
        }
        //endregion
    }
    //endregion

    //region Constructors
    public ForwardOnlyPathsTraversalCursor(TraversalCursorContext context) {
        super(context);
    }
    //endregion

    //region Private Methods
    protected AssignmentsQueryResult toQuery(int numResults) {
        AssignmentsQueryResult.Builder builder = instance();
        final Query pattern = getContext().getQueryResource().getQuery();
        builder.withPattern(pattern);
        // A selective RETURN (7.11b) trims rows, so two different matches can look alike: duplicates are then removed
        // on the whole matched path (one row per match), not on the trimmed row. RETURN * is as before.
        final boolean bySpec = projection().isActive();
        final Set<String> seen = new HashSet<>();
        (getContext().getTraversal().next(numResults)).forEach(path -> {
            if (usesEachRelationshipOnce(path) && (!bySpec || seen.add(pathKey(path))))
                builder.withAssignment(toAssignment(path));
        });
        AssignmentsQueryResult result = builder
                .withQueryId(context.getQueryResource().getQueryMetadata().getId())
                .withCursorId(context.getQueryResource().getCurrentCursorId())
                .withTimestamp(context.getQueryResource().getQueryMetadata().getCreationTime())
                .build();
        return bySpec ? result : AssignmentsQueryResult.distinct(result);
    }

    private static String pathKey(Path path) {
        return path.objects().stream()
                .filter(o -> o instanceof UniElement)
                .map(o -> elementKey((UniElement) o))
                .collect(Collectors.joining("\u0001"));
    }

    /**
     * A pattern matches each relationship at most once, as in Cypher: a path that walks back over the relationship it
     * came by ({@code (a)-[r1]->(b)<-[r2]-(c)} with r2 = r1) is not a match. An entity may appear more than once:
     * {@code (s:Service)<-[:Of]-(p)<-[:ChildOf]-(x)-[:Of]->(t:Service)} has t = s whenever a service calls itself
     * (KNOWN_ISSUES Q24; these rows were dropped as circles). A relationship is its type and id, so relationships of
     * different types read from one document (a span's ChildOf and Of) are different.
     */
    static boolean usesEachRelationshipOnce(Path path) {
        List<String> relationships = path.objects().stream()
                .filter(element -> element instanceof Edge)
                .map(element -> (UniElement) element)
                .filter(edge -> !GlobalConstants.Labels.PROMISE_FILTER.equals(edge.label()))
                .map(ForwardOnlyPathsTraversalCursor::elementKey)
                .collect(Collectors.toList());
        return new HashSet<>(relationships).size() == relationships.size();
    }

    private static String elementKey(UniElement element) {
        return String.join("\u0000",
                element instanceof org.apache.tinkerpop.gremlin.structure.Vertex ? "V" : "E",
                element.label(), element.id().toString());
    }

}
