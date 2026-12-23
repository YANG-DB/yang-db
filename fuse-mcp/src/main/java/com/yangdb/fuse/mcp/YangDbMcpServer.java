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

import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * F28: the YANG-DB MCP server, over stdio or streamable HTTP. A thin client of the service's REST API.
 * <p>
 * Settings (environment): {@code YANGDB_URL} (default {@code http://localhost:8888}), {@code YANGDB_API_KEY} or
 * {@code YANGDB_USER} + {@code YANGDB_PASSWORD} when the service has authentication on, {@code YANGDB_MCP_MAX_PAGE_SIZE}
 * (default 100); {@code YANGDB_EMBED_PROVIDER} and its settings for {@code search_by_text} ({@link EmbeddingClients});
 * {@code YANGDB_MCP_TRANSPORT} ({@code stdio}, the default, or {@code http}) and, for http, the
 * {@code YANGDB_MCP_HTTP_*} settings ({@link McpHttpServer.Settings}).
 */
public final class YangDbMcpServer {
    public static final String VERSION = "0.19.0-SNAPSHOT";

    private YangDbMcpServer() {
    }

    public static void main(String[] args) throws Exception {
        String url = env("YANGDB_URL", "http://localhost:8888");
        String authorization = HttpYangDbApi.authorization(System.getenv("YANGDB_API_KEY"),
                System.getenv("YANGDB_USER"), System.getenv("YANGDB_PASSWORD"));
        int maxPageSize = Integer.parseInt(env("YANGDB_MCP_MAX_PAGE_SIZE", String.valueOf(YangDbTools.DEFAULT_MAX_PAGE_SIZE)));
        HttpYangDbApi api = new HttpYangDbApi(url, authorization, Duration.ofSeconds(120));
        YangDbTools tools = new YangDbTools(api, maxPageSize, YangDbTools.DEFAULT_MAX_CHARS);
        TextSearchTool textSearch = textSearch(api, tools);
        McpJsonMapper json = McpJsonDefaults.getMapper();
        String transport = env("YANGDB_MCP_TRANSPORT", "stdio");
        if (transport.equals("http")) {
            McpHttpServer.Settings settings = McpHttpServer.Settings.fromEnvironment(System.getenv());
            // Jetty's threads keep the process alive, and Jetty stops itself at shutdown
            HttpYangDbApi credentialCheck = new HttpYangDbApi(url, null, Duration.ofSeconds(10));
            McpHttpServer server = McpHttpServer.start(settings, credentialCheck, json, spec -> configure(spec, tools, textSearch, json));
            System.err.println("yang-db MCP server " + VERSION + " ready on http://" + settings.host() + ":" + server.port()
                    + McpHttpServer.ENDPOINT + " (auth " + settings.auth().name().toLowerCase() + "), talking to " + url);
            return;
        }
        if (!transport.equals("stdio")) {
            throw new IllegalArgumentException("YANGDB_MCP_TRANSPORT is stdio or http, not " + transport);
        }
        McpSyncServer server = configure(McpServer.sync(new StdioServerTransportProvider(json)), tools, textSearch, json);
        // stdio: the transport keeps the process alive; stdout is the protocol, so log to stderr only
        Runtime.getRuntime().addShutdownHook(new Thread(server::close));
        System.err.println("yang-db MCP server " + VERSION + " ready, talking to " + url);
    }

    /** the same server on every transport: the tools, the resources and their templates */
    static McpSyncServer configure(McpServer.SyncSpecification<?> spec, YangDbTools tools, TextSearchTool textSearch, McpJsonMapper json) {
        return spec.serverInfo("yang-db", VERSION)
                .capabilities(McpSchema.ServerCapabilities.builder().tools(false).resources(false, false).build())
                .tools(specifications(tools, textSearch, json))
                .resources(YangDbMcpResources.resources(tools))
                .resourceTemplates(YangDbMcpResources.templates(tools))
                .build();
    }

    /** search_by_text when YANGDB_EMBED_PROVIDER is set (see {@link EmbeddingClients}), else null */
    private static TextSearchTool textSearch(YangDbApi api, YangDbTools tools) {
        EmbeddingClient embedder = EmbeddingClients.fromEnvironment(System.getenv());
        if (embedder == null) {
            return null;
        }
        System.err.println("search_by_text embeds with " + embedder.model());
        return new TextSearchTool(api, tools, embedder);
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isEmpty() ? fallback : value;
    }

    /** one specification per tool; an error (a refused write, an HTTP error) is a tool result with isError */
    public static List<SyncToolSpecification> specifications(YangDbTools tools, McpJsonMapper json) {
        List<SyncToolSpecification> specs = new ArrayList<>();
        specs.add(spec(json, "list_ontologies",
                "List the ontologies (graph schemas) this YANG-DB service holds, with their size. Start here.",
                "{\"type\":\"object\",\"properties\":{}}",
                args -> tools.listOntologies()));
        specs.add(spec(json, "get_ontology",
                "Get an ontology: its entity types, relationship types (with the entity types they connect) and the properties "
                        + "of each, with the optional aiContext (description, synonyms, instructions, example questions). "
                        + "Read this before writing a Cypher query: only these types and properties exist.",
                "{\"type\":\"object\",\"properties\":{\"ontology\":{\"type\":\"string\",\"description\":\"Ontology name, e.g. Dragons\"}},\"required\":[\"ontology\"]}",
                args -> tools.getOntology(string(args, "ontology"))));
        specs.add(spec(json, "run_cypher",
                "Run a read-only Cypher query (MATCH ... RETURN) and get one page of results. CREATE, MERGE, DELETE, SET, REMOVE "
                        + "and DROP are refused. Use labels and properties from get_ontology. resultFormat 'projection' saves every "
                        + "row and returns a query id for read_projection and aggregate_projection.",
                "{\"type\":\"object\",\"properties\":{"
                        + "\"ontology\":{\"type\":\"string\"},"
                        + "\"query\":{\"type\":\"string\",\"description\":\"Cypher, e.g. MATCH (d:Dragon) WHERE d.color = 'RED' RETURN d.name\"},"
                        + "\"pageSize\":{\"type\":\"integer\",\"description\":\"Rows per page, capped by the server (default 100)\"},"
                        + "\"resultFormat\":{\"type\":\"string\",\"enum\":[\"rows\",\"paths\",\"projection\"],\"description\":\"rows (default), paths, or projection (saves the rows)\"},"
                        + BUDGET_SCHEMA
                        + "},\"required\":[\"ontology\",\"query\"]}",
                args -> tools.runCypher(string(args, "ontology"), string(args, "query"), integer(args, "pageSize"), string(args, "resultFormat"), object(args, "budget"))));
        specs.add(spec(json, "explain_cypher",
                "Explain a read-only Cypher query: the plan the engine would run, without running it.",
                "{\"type\":\"object\",\"properties\":{\"ontology\":{\"type\":\"string\"},\"query\":{\"type\":\"string\"}},\"required\":[\"ontology\",\"query\"]}",
                args -> tools.explainCypher(string(args, "ontology"), string(args, "query"))));
        specs.add(spec(json, "list_projections",
                "List the queries that have saved results (made with run_cypher and resultFormat projection).",
                "{\"type\":\"object\",\"properties\":{\"ontology\":{\"type\":\"string\",\"description\":\"Only this ontology's\"}}}",
                args -> tools.listProjections(string(args, "ontology"))));
        specs.add(spec(json, "read_projection",
                "Read back a page of a query's saved results. Pass the previous page's 'next' as 'after' for the next page.",
                "{\"type\":\"object\",\"properties\":{\"queryId\":{\"type\":\"string\"},\"pageSize\":{\"type\":\"integer\"},\"after\":{\"type\":\"string\"}},\"required\":[\"queryId\"]}",
                args -> tools.readProjection(string(args, "queryId"), integer(args, "pageSize"), string(args, "after"))));
        specs.add(spec(json, "aggregate_projection",
                "Summarise a query's saved results without reading the rows: per tag, rows and distinct elements; with 'field', "
                        + "its most frequent values and statistics.",
                "{\"type\":\"object\",\"properties\":{\"queryId\":{\"type\":\"string\"},\"tag\":{\"type\":\"string\"},\"field\":{\"type\":\"string\"},\"size\":{\"type\":\"integer\"}},\"required\":[\"queryId\"]}",
                args -> tools.aggregateProjection(string(args, "queryId"), string(args, "tag"), string(args, "field"), integer(args, "size"))));
        return specs;
    }

    /** the tools, plus search_by_text when an embedding provider is configured ({@code textSearch} not null) */
    public static List<SyncToolSpecification> specifications(YangDbTools tools, TextSearchTool textSearch, McpJsonMapper json) {
        List<SyncToolSpecification> specs = specifications(tools, json);
        if (textSearch != null) {
            specs.add(spec(json, "search_by_text",
                    "Search by meaning: embeds 'text' with " + textSearch.model() + " on the server and runs your read-only "
                            + "Cypher with that vector as $v. The query needs exactly one knn(<var>.<field>, $v, <k>) on a labelled node, "
                            + "e.g. MATCH (p:Paper)<-[:authored]-(a:Author) WHERE knn(p.embedding, $v, 5) RETURN p.title, a.name. "
                            + "The field must be a knn_vector of the model's dimension (see get_ontology); the vector is never returned.",
                    "{\"type\":\"object\",\"properties\":{"
                            + "\"ontology\":{\"type\":\"string\"},"
                            + "\"text\":{\"type\":\"string\",\"description\":\"The question or phrase to search by meaning\"},"
                            + "\"query\":{\"type\":\"string\",\"description\":\"Cypher with knn(<var>.<field>, $v, <k>)\"},"
                            + "\"pageSize\":{\"type\":\"integer\"},"
                            + "\"resultFormat\":{\"type\":\"string\",\"enum\":[\"rows\",\"paths\",\"projection\"]}"
                            + "},\"required\":[\"ontology\",\"text\",\"query\"]}",
                    args -> textSearch.searchByText(string(args, "ontology"), string(args, "text"), string(args, "query"),
                            integer(args, "pageSize"), string(args, "resultFormat"))));
        }
        return specs;
    }

    /** run_cypher's optional traversal budget (F26), the engine's cursor-request {@code budget} */
    static final String BUDGET_SCHEMA = "\"budget\":{\"type\":\"object\",\"description\":\"Optional traversal budget for this query. "
            + "Each limit may be set higher or lower than the defaults, but the engine's own caps stay the ceiling: a value above "
            + "a cap runs at the cap. Left out: the engine's caps.\",\"properties\":{"
            + "\"maxNodes\":{\"type\":\"integer\",\"minimum\":1,\"description\":\"Nodes the traversal may reach\"},"
            + "\"maxFrontier\":{\"type\":\"integer\",\"minimum\":1,\"description\":\"Nodes one hop may expand\"},"
            + "\"maxEdgesPerNode\":{\"type\":\"integer\",\"minimum\":1,\"description\":\"Relationships one hop may follow from one node\"},"
            + "\"maxPaths\":{\"type\":\"integer\",\"minimum\":1,\"description\":\"Partial paths a variable-length relationship [:T*n..m] may hold at one level\"},"
            + "\"timeoutMs\":{\"type\":\"integer\",\"minimum\":1,\"description\":\"Milliseconds the traversal may take\"},"
            + "\"onBreach\":{\"type\":\"string\",\"enum\":[\"fail\",\"truncate\"],\"description\":\"fail (default): an error naming the limit; "
            + "truncate: the rows found so far, flagged truncated\"}"
            + "},\"additionalProperties\":false}";

    private interface Handler {
        String call(Map<String, Object> arguments) throws Exception;
    }

    private static SyncToolSpecification spec(McpJsonMapper json, String name, String description, String schema, Handler handler) {
        McpSchema.Tool tool = McpSchema.Tool.builder().name(name).description(description)
                .inputSchema(json, schema)
                .annotations(new McpSchema.ToolAnnotations(name, true, false, true, false, null))
                .build();
        return SyncToolSpecification.builder().tool(tool).callHandler((exchange, request) -> {
            try {
                Map<String, Object> arguments = request.arguments() == null ? Map.of() : request.arguments();
                return McpSchema.CallToolResult.builder().addTextContent(handler.call(arguments)).isError(false).build();
            } catch (Exception e) {
                return McpSchema.CallToolResult.builder().addTextContent(e.getMessage() == null ? e.toString() : e.getMessage()).isError(true).build();
            }
        }).build();
    }

    private static String string(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        return value == null ? null : value.toString();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        if (value == null) {
            return null;
        }
        if (!(value instanceof Map)) {
            throw new IllegalArgumentException("'" + name + "' is an object, not " + value);
        }
        return (Map<String, Object>) value;
    }

    private static Integer integer(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        if (value == null) {
            return null;
        }
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        return Integer.valueOf(value.toString());
    }
}
