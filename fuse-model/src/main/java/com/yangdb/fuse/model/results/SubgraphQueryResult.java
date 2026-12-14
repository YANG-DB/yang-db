package com.yangdb.fuse.model.results;

/*-
 * #%L
 * fuse-model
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

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * F27: one page of a {@code subgraph} cursor: the distinct nodes and edges the query matched, instead of one row per
 * match. A compact graph for drawing and for an LLM's context.
 * <pre>
 * {"resultType": "subgraph", "rows": 2,
 *  "nodes": [{"id": "p1", "type": "Person", "hop": 0, "tags": ["A"], "properties": {"name": "Brandon"}}, ...],
 *  "edges": [{"id": "o7", "type": "Own", "hop": 1, "tag": "B",
 *             "source": {"id": "p1", "type": "Person"}, "target": {"id": "d3", "type": "Dragon"},
 *             "properties": {"since": "2010-01-01"}}, ...]}
 * </pre>
 * A node is its type and id (ids are unique per type only). {@code hop} is the pattern distance from the pattern's
 * first node: 0 for it, 1 for a node one relationship away, and so on; an edge's hop is that of its farther end. Nodes
 * and edges come nearest first (by hop, then type, then id). Each
 * page holds only the nodes and edges no earlier page of the cursor sent; {@code rows} is the number of matches the
 * page read, so a page with fewer rows than asked for is the last.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.EXISTING_PROPERTY, property = "resultType")
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonPropertyOrder({"resultType", "queryId", "cursorId", "timestamp", "rows", "nodes", "edges"})
public class SubgraphQueryResult extends QueryResultBase {
    public SubgraphQueryResult() {
        this.nodes = new ArrayList<>();
        this.edges = new ArrayList<>();
    }

    @JsonIgnore
    @Override
    public int getSize() {
        return rows;
    }

    /**
     * written as a plain property too (as AssignmentsQueryResult does): a page's data is serialized as an Object,
     * where the base class's type id is not written
     */
    public String getResultType() {
        return "subgraph";
    }

    /** the matches this page read */
    public int getRows() {
        return rows;
    }

    public void setRows(int rows) {
        this.rows = rows;
    }

    public List<Node> getNodes() {
        return nodes;
    }

    public void setNodes(List<Node> nodes) {
        this.nodes = nodes;
    }

    public List<Edge> getEdges() {
        return edges;
    }

    public void setEdges(List<Edge> edges) {
        this.edges = edges;
    }

    /** an edge's end: the node's id and type */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonPropertyOrder({"id", "type"})
    public static class End {
        public End() {
        }

        public End(String id, String type) {
            this.id = id;
            this.type = type;
        }

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public String getType() {
            return type;
        }

        public void setType(String type) {
            this.type = type;
        }

        private String id;
        private String type;
    }

    /**
     * a node: id, type, hop, the pattern tags it matched, and its properties (those the query returns); with a ranked
     * cursor (F25) also its score
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonPropertyOrder({"id", "type", "hop", "score", "tags", "properties"})
    public static class Node extends End {
        public Node() {
            this.tags = new TreeSet<>();
            this.properties = new LinkedHashMap<>();
        }

        public Node(String id, String type, Integer hop) {
            super(id, type);
            this.hop = hop;
            this.tags = new TreeSet<>();
            this.properties = new LinkedHashMap<>();
        }

        public Integer getHop() {
            return hop;
        }

        public void setHop(Integer hop) {
            this.hop = hop;
        }

        /** F25: how strongly the node connects to the start nodes; null (left out) when the cursor does not rank */
        public Double getScore() {
            return score;
        }

        public void setScore(Double score) {
            this.score = score;
        }

        public Set<String> getTags() {
            return tags;
        }

        public void setTags(Set<String> tags) {
            this.tags = tags;
        }

        public Map<String, Object> getProperties() {
            return properties;
        }

        public void setProperties(Map<String, Object> properties) {
            this.properties = properties;
        }

        private Integer hop;
        private Double score;
        private Set<String> tags;
        private Map<String, Object> properties;
    }

    /** an edge: id, type, hop, its pattern tag, its two ends (stored direction: source to target), its properties */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonPropertyOrder({"id", "type", "hop", "tag", "source", "target", "properties"})
    public static class Edge {
        public Edge() {
            this.properties = new LinkedHashMap<>();
        }

        public Edge(String id, String type, Integer hop, String tag, End source, End target) {
            this.id = id;
            this.type = type;
            this.hop = hop;
            this.tag = tag;
            this.source = source;
            this.target = target;
            this.properties = new LinkedHashMap<>();
        }

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public String getType() {
            return type;
        }

        public void setType(String type) {
            this.type = type;
        }

        public Integer getHop() {
            return hop;
        }

        public void setHop(Integer hop) {
            this.hop = hop;
        }

        public String getTag() {
            return tag;
        }

        public void setTag(String tag) {
            this.tag = tag;
        }

        public End getSource() {
            return source;
        }

        public void setSource(End source) {
            this.source = source;
        }

        public End getTarget() {
            return target;
        }

        public void setTarget(End target) {
            this.target = target;
        }

        public Map<String, Object> getProperties() {
            return properties;
        }

        public void setProperties(Map<String, Object> properties) {
            this.properties = properties;
        }

        private String id;
        private String type;
        private Integer hop;
        private String tag;
        private End source;
        private End target;
        private Map<String, Object> properties;
    }

    private int rows;
    private List<Node> nodes;
    private List<Edge> edges;
}
