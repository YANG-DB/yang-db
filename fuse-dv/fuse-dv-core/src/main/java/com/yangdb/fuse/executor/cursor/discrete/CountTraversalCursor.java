package com.yangdb.fuse.executor.cursor.discrete;

/*-
 * #%L
 * fuse-dv-core
 * %%
 * Copyright (C) 2016 - 2019 The Fuse Graph Database Project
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
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.results.AssignmentCount;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.transport.cursor.CreateCsvCursorRequest;
import org.apache.tinkerpop.gremlin.structure.Edge;
import org.apache.tinkerpop.gremlin.structure.Element;
import org.apache.tinkerpop.gremlin.structure.Vertex;

import org.apache.tinkerpop.gremlin.process.traversal.Path;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import static com.yangdb.fuse.model.results.AssignmentsQueryResult.Builder.instance;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.summingInt;

public class CountTraversalCursor extends PathsTraversalCursor {
    public static class Factory implements CursorFactory {
        //region CursorFactory Implementation
        @Override
        public Cursor createCursor(Context context) {
            return new CountTraversalCursor((TraversalCursorContext) context);
        }
        //endregion
    }

    public CountTraversalCursor(TraversalCursorContext context) {
        super(context);
    }

    @Override
    public AssignmentsQueryResult getNextResults(int numResults) {
        return super.getNextResults(numResults);
    }

    protected AssignmentsQueryResult toQuery(int numResults) {
        AssignmentsQueryResult.Builder builder = instance();
        final Query pattern = getContext().getQueryResource().getQuery();
        builder.withPattern(pattern);
        Map<String, AtomicLong> labelsCount = new HashMap<>();
        //build assignments
        if (!getContext().getTraversal().hasNext()) {
            labelsCount.put("Elements",new AtomicLong(0));
        } else {
            while (getContext().getTraversal().hasNext()) {
                // each distinct match once, as the other cursors (7.13)
                (getContext().getTraversal().next(numResults)).stream().filter(distinctMatches()::firstTime).forEach(path -> {
                    Map<String, Long> collect = returnedElements(path).stream()
                            .collect(groupingBy(Element::label, Collectors.counting()));

                    collect.forEach((key, value) -> {
                        if (labelsCount.containsKey(key))
                            labelsCount.get(key).addAndGet(value);
                        else
                            labelsCount.put(key, new AtomicLong(value));
                    });
                });
            }
        }
        return builder.withAssignment(new AssignmentCount(labelsCount))
                .withPattern(context.getQueryResource().getQuery())
                .withCursorId(context.getQueryResource().getCurrentCursorId())
                .withQueryId(context.getQueryResource().getQueryMetadata().getId())
                .withTimestamp(context.getQueryResource().getQueryMetadata().getCreationTime())
                .build();
    }

    /**
     * The elements of a path that RETURN lists (7.11b); every element when there is no return spec, as before. A
     * variable-length relationship (F2.2) counts once per path, as the one variable it is, and the nodes inside it
     * are not counted: the count is of paths, not of the hops they take.
     */
    protected List<Element> returnedElements(Path path) {
        List<Object> objects = path.objects();
        List<Binding> bindings = bindings(path);
        List<Element> returned = new ArrayList<>();
        for (int i = 0; i < objects.size(); i++) {
            Element element = (Element) objects.get(i);
            Binding binding = bindings.get(i);
            if (binding == null || binding.level() > 1 || (binding.level() == 1 && element instanceof Vertex)) {
                continue;
            }
            String tag = element instanceof Edge && this.eRels != null && this.eRels.containsKey(binding.label())
                    ? this.eRels.get(binding.label())._2().geteTag()
                    : binding.label();
            if (projection().returned(tag)) {
                returned.add(element);
            }
        }
        return returned;
    }
}
