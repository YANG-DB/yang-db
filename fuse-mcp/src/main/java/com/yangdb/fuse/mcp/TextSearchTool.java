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
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@code search_by_text}: a knn query from text, with the vector made and sent here so it never passes through the
 * agent's context (follow-up (d) of F28). The agent writes the query with {@code knn(<var>.<field>, $v, <k>)}; the tool
 * checks it is read-only, reads the field's {@code knn_vector(dim, ...)} from the ontology, embeds the text with the
 * configured {@link EmbeddingClient}, refuses a vector of another length, and runs the query on
 * {@code POST /fuse/query/cypher} with the vector as the parameter {@code v}. The engine does not embed.
 */
public class TextSearchTool {
    /** a question, not a document: Titan v2 takes up to 8,192 tokens, this stays well under */
    public static final int MAX_TEXT_CHARS = 8_000;
    /** the stored query (and its vector) expires after this; saved projection rows do not */
    static final long QUERY_TTL_MS = 300_000;
    /** the engine's cursor for rows, the one {@code run_cypher} gets by default */
    static final String ROWS_CURSOR = "forwardPaths";

    private static final String NAME = "[A-Za-z_][A-Za-z0-9_]*";
    private static final Pattern KNN_V = Pattern.compile("(?i)\\bknn\\s*\\(\\s*(" + NAME + ")\\s*\\.\\s*(" + NAME + ")\\s*,\\s*\\$v\\s*,");
    private static final Pattern ANY_KNN = Pattern.compile("(?i)\\bknn\\s*\\(");
    private static final Pattern DIMENSION = Pattern.compile("^\\s*knn_vector\\s*\\(\\s*(\\d+)");
    private static final Pattern ARN = Pattern.compile("arn:aws[a-z-]*:[^\\s\"',)]*");
    private static final Pattern ACCOUNT = Pattern.compile("\\b\\d{12}\\b");
    private static final Pattern ACCESS_KEY = Pattern.compile("\\b(AKIA|ASIA)[A-Z0-9]{16}\\b");

    private final YangDbApi api;
    private final YangDbTools tools;
    private final EmbeddingClient embedder;
    private final ObjectMapper mapper = new ObjectMapper();

    public TextSearchTool(YangDbApi api, YangDbTools tools, EmbeddingClient embedder) {
        this.api = api;
        this.tools = tools;
        this.embedder = embedder;
    }

    public String model() {
        return embedder.model();
    }

    public String searchByText(String ontology, String text, String query, Integer pageSize, String resultFormat) throws IOException {
        YangDbTools.require(ontology, "ontology");
        YangDbTools.require(text, "text");
        if (text.length() > MAX_TEXT_CHARS) {
            throw new IllegalArgumentException("'text' is " + text.length() + " characters; at most " + MAX_TEXT_CHARS + " (embed a question, not a document)");
        }
        CypherGuard.requireReadOnly(query);
        String format = resultFormat == null || resultFormat.isEmpty() ? "rows" : resultFormat;
        if (!YangDbTools.FORMATS.containsKey(format)) {
            throw new IllegalArgumentException("Unknown resultFormat '" + format + "'; one of " + YangDbTools.FORMATS.keySet());
        }

        // the query: exactly one knn, on $v, on a labelled node
        Matcher knn = KNN_V.matcher(query);
        int all = count(ANY_KNN.matcher(query));
        if (!knn.find() || all != 1) {
            throw new IllegalArgumentException("search_by_text needs exactly one knn(<var>.<field>, $v, <k>) in the query, "
                    + "e.g. MATCH (p:Paper) WHERE knn(p.embedding, $v, 5) RETURN p.title");
        }
        String variable = knn.group(1);
        String field = knn.group(2);
        Matcher labelled = Pattern.compile("\\(\\s*" + Pattern.quote(variable) + "\\s*:\\s*(" + NAME + ")").matcher(query);
        if (!labelled.find()) {
            throw new IllegalArgumentException("Give '" + variable + "' its label in the pattern, e.g. (" + variable + ":Paper)");
        }
        String label = labelled.group(1);
        int dimension = dimension(ontology, label, field);

        // the vector: made here, checked here, never returned
        float[] vector;
        try {
            vector = embedder.embed(text);
        } catch (Exception e) {
            throw new IOException("Embedding failed with " + embedder.model() + ": " + redact(e.getMessage() == null ? e.toString() : e.getMessage()));
        }
        if (vector == null || vector.length == 0) {
            throw new IOException("Embedding failed with " + embedder.model() + ": no vector");
        }
        if (vector.length != dimension) {
            throw new IllegalArgumentException("Dimension mismatch: " + embedder.model() + " makes vectors of " + vector.length
                    + " numbers, but " + label + "." + field + " is knn_vector(" + dimension + ", ...). The stored vectors come from "
                    + "another model; nothing was sent. Configure the model that embedded the data.");
        }

        ObjectNode body = mapper.createObjectNode();
        String id = "mcp-search-" + UUID.randomUUID();
        body.put("id", id);
        body.put("name", id);
        body.put("type", "cypher");
        body.put("ontology", ontology);
        body.put("query", query);
        body.put("ttl", QUERY_TTL_MS);
        ArrayNode v = body.putObject("parameters").putArray("v");
        for (float x : vector) {
            v.add(x);
        }
        ObjectNode cursor = body.putObject("createCursorRequest");
        String cursorType = YangDbTools.FORMATS.get(format);
        cursor.put("cursorType", cursorType == null ? ROWS_CURSOR : cursorType);
        ObjectNode page = cursor.putObject("createPageRequest");
        page.put("pageSize", tools.cap(pageSize));
        page.put("fetch", true);

        String answer = api.post("/fuse/query/cypher", body.toString());
        ObjectNode out = mapper.createObjectNode();
        out.put("embeddedWith", embedder.model());
        out.put("knnField", label + "." + field);
        out.put("dimensions", dimension);
        try {
            out.set("answer", mapper.readTree(answer));
        } catch (IOException e) {
            out.put("answer", answer);
        }
        return tools.render(out.toString());
    }

    /** the n of the field's knn_vector(n, ...) on the entity type, from the ontology */
    private int dimension(String ontology, String label, String field) throws IOException {
        JsonNode root = mapper.readTree(api.get("/fuse/catalog/ontology/" + YangDbTools.segment(ontology), new LinkedHashMap<>()));
        JsonNode source = root.has("data") ? root.get("data") : root;
        JsonNode entity = null;
        for (JsonNode type : source.path("entityTypes")) {
            if (label.equals(type.path("eType").asText()) || label.equals(type.path("name").asText())) {
                entity = type;
            }
        }
        if (entity == null) {
            throw new IllegalArgumentException("Ontology " + ontology + " has no entity type " + label);
        }
        boolean has = false;
        for (JsonNode name : entity.path("properties")) {
            has |= field.equals(name.asText());
        }
        if (!has) {
            throw new IllegalArgumentException(label + " has no property " + field);
        }
        for (JsonNode p : source.path("properties")) {
            if (field.equals(p.path("pType").asText())) {
                Matcher m = DIMENSION.matcher(p.path("type").asText());
                if (m.find()) {
                    return Integer.parseInt(m.group(1));
                }
                throw new IllegalArgumentException(label + "." + field + " is " + p.path("type").asText() + ", not a knn_vector");
            }
        }
        throw new IllegalArgumentException("Ontology " + ontology + " does not define the property " + field);
    }

    /** a provider's message without ARNs, account ids or access key ids, and not too long */
    static String redact(String message) {
        String out = ARN.matcher(message).replaceAll("arn:(redacted)");
        out = ACCESS_KEY.matcher(out).replaceAll("(access key id)");
        out = ACCOUNT.matcher(out).replaceAll("(account)");
        return out.length() > 500 ? out.substring(0, 500) + "..." : out;
    }

    private static int count(Matcher m) {
        int n = 0;
        while (m.find()) {
            n++;
        }
        return n;
    }
}
