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

import io.modelcontextprotocol.server.McpServerFeatures.SyncResourceSpecification;
import io.modelcontextprotocol.server.McpServerFeatures.SyncResourceTemplateSpecification;
import io.modelcontextprotocol.spec.McpSchema;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Read-only MCP resources that help an agent write Cypher: the Cypher cheat sheet, the list of ontologies and one
 * ontology by name. The ontology views call the same {@link YangDbTools} methods as the tools, so there is one
 * implementation of what an ontology digest holds.
 */
public final class YangDbMcpResources {
    public static final String ONTOLOGIES_URI = "yangdb://ontologies";
    public static final String ONTOLOGY_TEMPLATE = "yangdb://ontology/{ontology}";
    private static final String ONTOLOGY_PREFIX = "yangdb://ontology/";

    private YangDbMcpResources() {
    }

    public static List<SyncResourceSpecification> resources(YangDbTools tools) {
        List<SyncResourceSpecification> list = new ArrayList<>();
        list.add(new SyncResourceSpecification(
                McpSchema.Resource.builder().uri(AgentGuidance.CHEAT_SHEET_URI).name("cypher_cheat_sheet")
                        .description("What Cypher the engine accepts and refuses, with worked examples. Read before writing a query.")
                        .mimeType("text/markdown").build(),
                (exchange, request) -> read(request.uri(), "text/markdown", () -> AgentGuidance.CHEAT_SHEET)));
        list.add(new SyncResourceSpecification(
                McpSchema.Resource.builder().uri(ONTOLOGIES_URI).name("ontologies")
                        .description("The ontologies this service holds, with their size (the same data as the list_ontologies tool).")
                        .mimeType("application/json").build(),
                (exchange, request) -> read(request.uri(), "application/json", tools::listOntologies)));
        return list;
    }

    public static List<SyncResourceTemplateSpecification> templates(YangDbTools tools) {
        List<SyncResourceTemplateSpecification> list = new ArrayList<>();
        list.add(new SyncResourceTemplateSpecification(
                new McpSchema.ResourceTemplate(ONTOLOGY_TEMPLATE, "ontology",
                        "One ontology digested for query writing: entity types, relationship types, properties and aiContext "
                                + "(the same data as the get_ontology tool).",
                        "application/json", null),
                (exchange, request) -> {
                    String uri = request.uri();
                    if (uri == null || !uri.startsWith(ONTOLOGY_PREFIX) || uri.length() == ONTOLOGY_PREFIX.length()) {
                        throw new IllegalArgumentException("Not an ontology resource: " + uri);
                    }
                    String name = java.net.URLDecoder.decode(uri.substring(ONTOLOGY_PREFIX.length()), java.nio.charset.StandardCharsets.UTF_8);
                    return read(uri, "application/json", () -> tools.getOntology(name));
                }));
        return list;
    }

    private interface Body {
        String get() throws IOException;
    }

    private static McpSchema.ReadResourceResult read(String uri, String mimeType, Body body) {
        try {
            return new McpSchema.ReadResourceResult(List.of(new McpSchema.TextResourceContents(uri, mimeType, body.get())));
        } catch (IOException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }
}
