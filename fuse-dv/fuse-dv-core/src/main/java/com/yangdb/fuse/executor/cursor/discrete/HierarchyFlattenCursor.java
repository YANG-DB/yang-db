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
import com.yangdb.fuse.executor.cursor.BaseCursor;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.model.results.*;
import com.yangdb.fuse.model.transport.cursor.CreateHierarchyFlattenCursorRequest;
import com.opencsv.CSVWriter;
import javaslang.collection.Stream;
import javaslang.control.Option;

import java.io.StringWriter;
import java.util.*;

public class HierarchyFlattenCursor extends BaseCursor {
    //region Factory
    public static class Factory implements CursorFactory {
        //region CursorFactory Implementation
        @Override
        public Cursor createCursor(Context context) {
            return new HierarchyFlattenCursor(
                    new PathsTraversalCursor((TraversalCursorContext)context),
                    (CreateHierarchyFlattenCursorRequest)context.getCursorRequest());
        }
        //endregion
    }
    //endregion

    //region Constructors
    public HierarchyFlattenCursor(PathsTraversalCursor innerCursor, CreateHierarchyFlattenCursorRequest cursorRequest) {
        super(innerCursor.getContext());
        this.innerCursor = innerCursor;
    }
    //endregion

    //region Cursor Implementation
    @Override
    public QueryResultBase getNextResults(int numResults) {
        // the rows show the id only
        Map<String, Set<String>> childMap = new HashMap<>();
        List<String> roots = new ArrayList<>();
        Map<String, String> idByVertex = new HashMap<>();

        AssignmentsQueryResult<Entity,Relationship> nextResults;
        do{
            nextResults = this.innerCursor.getNextResults(numResults);
            for (Assignment<Entity,Relationship> assignment : nextResults.getAssignments()) {
                Entity child = Stream.ofAll(assignment.getEntities()).find(e -> e.geteTag().contains("Child")).get();
                Option<Entity> parent = Stream.ofAll(assignment.getEntities()).find(e -> e.geteTag().contains("Parent"));

                String childKey = key(child);
                idByVertex.put(childKey, child.geteID());
                if(!parent.isEmpty()){
                    String parentKey = key(parent.get());
                    Set<String> children = childMap.computeIfAbsent(parentKey, p -> new HashSet<>());
                    children.add(childKey);
                    idByVertex.put(parentKey, parent.get().geteID());
                }else{
                    roots.add(childKey);
                }
            }
        }
        while(nextResults.getSize() > 0);

        Set<String> handledVertices = new HashSet<>();

        List<HierarchyPath> paths = new ArrayList<>();
        Stack<String> nodeStack = new Stack<>();
        for (String root : roots) {
            paths.addAll(visitNode(root, nodeStack, handledVertices, childMap));
        }

        if(handledVertices.size() != idByVertex.size()){
            throw new IllegalArgumentException("Hierarchy contains cycle, cannot flatten");
        }

        CsvQueryResult.Builder builder = CsvQueryResult.Builder.instance();

        for (HierarchyPath path : paths) {
            StringWriter writer = new StringWriter();
            CSVWriter csvWriter = new CSVWriter(writer, separator, quotechar,"");
            csvWriter.writeNext(new String[] {idByVertex.get(path.getParent()), idByVertex.get(path.getChild()), Integer.toString(path.getDist())});
            builder.withLine(writer.getBuffer().toString());
        }
        return builder.build();
    }
    //endregion

    //region Private Methods
    /**
     * Entities of different types may share an id, so the key is type and id (Q109). A Filter entity (F51.1) is a stored
     * entity of its base type: matched as the filter in one row and as the base in another, it is one vertex.
     */
    private String key(Entity entity) {
        String type = Stream.ofAll(getContext().getSchemaProvider().getVertexSchemas(entity.geteType()))
                .flatMap(schema -> Option.ofOptional(schema.getFilterOf()))
                .headOption().getOrElse(entity.geteType());
        return type + ":" + entity.geteID();
    }

    private Collection<? extends HierarchyPath> visitNode(String node, Stack<String> nodeStack, Set<String> handledVertices,  Map<String, Set<String>> childMap) {
        List<HierarchyPath> paths = new ArrayList<>();

        if(!handledVertices.contains(node)){
            paths.add(new HierarchyPath(node, node, 0));
        }

        handledVertices.add(node);

        for(int i = 0; i < nodeStack.size(); i++){
            String parent = nodeStack.get(i);
            int dist = nodeStack.size() - i;
            paths.add(new HierarchyPath(parent, node, dist));
            paths.add(new HierarchyPath(node, parent, -1 * dist));
        }

        nodeStack.push(node);

        Set<String> stackSet = new HashSet<>(nodeStack);
        if(stackSet.size() < nodeStack.size()){
            throw new IllegalArgumentException("Hierarchy contains cycle, cannot flatten");
        }

        for (String child : childMap.getOrDefault(node, new HashSet<>())){
            paths.addAll(visitNode(child, nodeStack, handledVertices, childMap));

        };

        nodeStack.pop();


        return paths;
    }

    @Override
    public TraversalCursorContext getContext() {
        return innerCursor.getContext();
    }

    //endregion

    //region Fields
    private PathsTraversalCursor innerCursor;
    private char separator = ',';
    private char quotechar = '"';
    //endregion

    //region HierarchyPath
    private class HierarchyPath{
        private String parent;
        private String child;
        private int dist;

        public HierarchyPath(String parent, String child, int dist) {
            this.parent = parent;
            this.child = child;
            this.dist = dist;
        }

        public String getParent() {
            return parent;
        }

        public void setParent(String parent) {
            this.parent = parent;
        }

        public String getChild() {
            return child;
        }

        public void setChild(String child) {
            this.child = child;
        }

        public int getDist() {
            return dist;
        }

        public void setDist(int dist) {
            this.dist = dist;
        }
    }
    //endregion
}
