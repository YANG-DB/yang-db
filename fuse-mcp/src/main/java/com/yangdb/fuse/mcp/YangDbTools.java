package com.yangdb.fuse.mcp;

/*-
 * #%L
 * fuse-mcp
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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The tools of the MCP server, as plain methods over {@link YangDbApi} (F28). Every tool is read-only: Cypher is
 * checked by {@link CypherGuard} and the page size is capped before anything is sent.
 */
public class YangDbTools {
    public static final int DEFAULT_MAX_PAGE_SIZE = 100;
    public static final int DEFAULT_MAX_CHARS = 100_000;

    /**
     * The result formats of {@code run_cypher}, mapped to the engine's cursor type. A null cursor type means the
     * service's default (rows).
     * <p>
     * HOOK (F27): the {@code subgraph} cursor (distinct nodes and edges instead of one row per match) is being added by
     * stream G2. When it lands, add {@code FORMATS.put("subgraph", "<cursor type name>")} here and the name to the
     * {@code resultFormat} enum in {@link YangDbMcpServer}; nothing else changes.
     */
    static final Map<String, String> FORMATS = new LinkedHashMap<>();

    static {
        FORMATS.put("rows", null);
        FORMATS.put("paths", "paths");
        FORMATS.put("projection", "projection");
    }

    private final YangDbApi api;
    private final int maxPageSize;
    private final int maxChars;
    private final ObjectMapper mapper = new ObjectMapper();

    public YangDbTools(YangDbApi api) {
        this(api, DEFAULT_MAX_PAGE_SIZE, DEFAULT_MAX_CHARS);
    }

    public YangDbTools(YangDbApi api, int maxPageSize, int maxChars) {
        this.api = api;
        this.maxPageSize = maxPageSize;
        this.maxChars = maxChars;
    }

    /** list_ontologies: each ontology's name and its size */
    public String listOntologies() throws IOException {
        JsonNode data = data(api.get("/fuse/catalog/ontology", new LinkedHashMap<>()));
        ArrayNode out = mapper.createArrayNode();
        for (JsonNode ontology : data) {
            ObjectNode item = out.addObject();
            item.put("ontology", ontology.path("ont").asText());
            item.put("entityTypes", ontology.path("entityTypes").size());
            item.put("relationshipTypes", ontology.path("relationshipTypes").size());
        }
        return render(out);
    }

    /**
     * get_ontology: the types, properties and relationships an agent needs to write a query, each with its optional
     * aiContext (F46) when the ontology has one.
     */
    public String getOntology(String ontology) throws IOException {
        require(ontology, "ontology");
        JsonNode source = data(api.get("/fuse/catalog/ontology/" + segment(ontology), new LinkedHashMap<>()));
        Map<String, JsonNode> properties = new LinkedHashMap<>();
        for (JsonNode p : source.path("properties")) {
            properties.put(p.path("pType").asText(), p);
        }
        ObjectNode out = mapper.createObjectNode();
        out.put("ontology", source.path("ont").asText(ontology));
        ArrayNode entities = out.putArray("entityTypes");
        for (JsonNode type : source.path("entityTypes")) {
            ObjectNode item = entities.addObject();
            item.put("type", type.path("eType").asText());
            copyAi(type, item);
            item.set("properties", describe(type.path("properties"), properties));
            if (type.has("parentType")) {
                item.set("parentType", type.get("parentType"));
            }
        }
        ArrayNode relations = out.putArray("relationshipTypes");
        for (JsonNode type : source.path("relationshipTypes")) {
            ObjectNode item = relations.addObject();
            item.put("type", type.path("rType").asText());
            item.put("directional", type.path("directional").asBoolean());
            ArrayNode pairs = item.putArray("connects");
            for (JsonNode pair : type.path("ePairs")) {
                pairs.add("(" + pair.path("eTypeA").asText() + ")-[:" + type.path("rType").asText() + "]->(" + pair.path("eTypeB").asText() + ")");
            }
            copyAi(type, item);
            item.set("properties", describe(type.path("properties"), properties));
        }
        return render(out);
    }

    /** run_cypher: a read-only query, one page of at most {@code maxPageSize} rows */
    public String runCypher(String ontology, String query, Integer pageSize, String resultFormat) throws IOException {
        require(ontology, "ontology");
        CypherGuard.requireReadOnly(query);
        String format = resultFormat == null || resultFormat.isEmpty() ? "rows" : resultFormat;
        if (!FORMATS.containsKey(format)) {
            throw new IllegalArgumentException("Unknown resultFormat '" + format + "'; one of " + FORMATS.keySet());
        }
        Map<String, String> params = new LinkedHashMap<>();
        params.put("cypher", query);
        params.put("ontology", ontology);
        params.put("pageSize", String.valueOf(cap(pageSize)));
        if (FORMATS.get(format) != null) {
            params.put("cursorType", FORMATS.get(format));
        }
        try {
            return render(api.get("/fuse/query/cypher/run", params));
        } catch (YangDbApiException e) {
            throw taught(e);
        }
    }

    /** the service's refusal as it is, plus what to write instead (see {@link AgentGuidance}) */
    private static YangDbApiException taught(YangDbApiException e) {
        String message = e.getMessage();
        String hint = AgentGuidance.hint(message);
        if (hint.isEmpty()) {
            return e;
        }
        String prefix = "YANG-DB answered HTTP " + e.getStatus() + ": ";
        return new YangDbApiException(e.getStatus(), message.startsWith(prefix) ? message.substring(prefix.length()) : message, hint);
    }

    /**
     * explain_cypher: how the engine reads and plans the query, without running it. It stores the query under a
     * throwaway id, prints its plan and deletes it again.
     */
    public String explainCypher(String ontology, String query) throws IOException {
        require(ontology, "ontology");
        CypherGuard.requireReadOnly(query);
        String id = "mcp-explain-" + UUID.randomUUID();
        ObjectNode body = mapper.createObjectNode();
        body.put("id", id);
        body.put("name", id);
        body.put("ontology", ontology);
        body.put("query", query);
        body.put("ttl", 60000);
        try {
            api.post("/fuse/query/cypher", body.toString());
        } catch (YangDbApiException e) {
            throw taught(e);
        }
        try {
            return render(api.get("/fuse/query/" + id + "/plan/print", new LinkedHashMap<>()));
        } finally {
            try {
                api.delete("/fuse/query/" + id);
            } catch (IOException ignored) {
                // the query expires on its own (ttl)
            }
        }
    }

    /** list_projections: the queries with saved results (run_cypher with resultFormat projection saves one) */
    public String listProjections(String ontology) throws IOException {
        Map<String, String> params = new LinkedHashMap<>();
        if (ontology != null && !ontology.isEmpty()) {
            params.put("ontology", ontology);
        }
        return render(api.get("/fuse/projection", params));
    }

    /** read_projection: a page of a query's saved rows; pass the previous page's {@code next} as {@code after} */
    public String readProjection(String queryId, Integer pageSize, String after) throws IOException {
        require(queryId, "queryId");
        Map<String, String> params = new LinkedHashMap<>();
        params.put("pageSize", String.valueOf(cap(pageSize)));
        if (after != null && !after.isEmpty()) {
            params.put("after", after);
        }
        return render(api.get("/fuse/query/" + segment(queryId) + "/projection", params));
    }

    /** aggregate_projection: per tag counts, and with a field its most frequent values, over a query's saved rows */
    public String aggregateProjection(String queryId, String tag, String field, Integer size) throws IOException {
        require(queryId, "queryId");
        Map<String, String> params = new LinkedHashMap<>();
        if (tag != null && !tag.isEmpty()) {
            params.put("tag", tag);
        }
        if (field != null && !field.isEmpty()) {
            params.put("field", field);
        }
        if (size != null) {
            params.put("size", String.valueOf(Math.max(1, Math.min(size, maxPageSize))));
        }
        return render(api.get("/fuse/query/" + segment(queryId) + "/projection/aggregate", params));
    }

    //region helpers
    private int cap(Integer pageSize) {
        return pageSize == null ? maxPageSize : Math.max(1, Math.min(pageSize, maxPageSize));
    }

    private static void require(String value, String name) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("'" + name + "' is required");
        }
    }

    /** one path segment: no slashes, so an id can't reach another route */
    private static String segment(String value) {
        if (value.contains("/") || value.contains("?") || value.contains("#") || value.contains("..")) {
            throw new IllegalArgumentException("Not a valid name: " + value);
        }
        return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
    }

    private JsonNode data(String body) throws IOException {
        JsonNode root = mapper.readTree(body);
        return root.has("data") ? root.get("data") : root;
    }

    private ArrayNode describe(JsonNode names, Map<String, JsonNode> definitions) {
        ArrayNode out = mapper.createArrayNode();
        Set<String> seen = new LinkedHashSet<>();
        for (JsonNode name : names) {
            if (!seen.add(name.asText())) {
                continue;
            }
            ObjectNode item = out.addObject();
            item.put("name", name.asText());
            JsonNode definition = definitions.get(name.asText());
            if (definition != null) {
                item.put("type", definition.path("type").asText());
                copyAi(definition, item);
            }
        }
        return out;
    }

    private static void copyAi(JsonNode from, ObjectNode to) {
        if (from.has("aiContext")) {
            to.set("aiContext", from.get("aiContext"));
        }
    }

    private String render(JsonNode node) {
        return render(node.toString());
    }

    private String render(String text) {
        if (text.length() <= maxChars) {
            return text;
        }
        return text.substring(0, maxChars) + "\n... truncated at " + maxChars + " characters; ask for a smaller pageSize or a narrower RETURN";
    }
    //endregion
}
