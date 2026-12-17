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

import java.io.IOException;

/**
 * Turns text into a vector for a {@code knn(...)} query; used by the {@code search_by_text} tool. The engine never
 * embeds (decided 2026-12-14): the model, its credentials and its cost stay next to this server.
 * <p>
 * EXTENSION POINT: Amazon Bedrock ({@link BedrockEmbeddingClient}) is the only provider today. Another provider
 * (OpenAI, a local sentence-transformers server, ...) is one class implementing this interface plus one {@code case}
 * in {@link EmbeddingClients#fromEnvironment}; the tool, its checks and its tests do not change. An implementation must
 * not put credentials in {@link #model()}, in exception messages or on stdout (stdout is the MCP protocol).
 */
public interface EmbeddingClient {
    /** the provider and model id (with its version and dimensions, when it has them), shown to the agent and in errors */
    String model();

    /**
     * The vector of {@code text}.
     *
     * @throws IOException when the provider fails (no credentials, refused, unreachable); the message is shown to the agent
     */
    float[] embed(String text) throws IOException;
}
