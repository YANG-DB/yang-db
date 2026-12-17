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

import java.util.Map;

/**
 * Builds the {@link EmbeddingClient} the environment asks for, or none.
 * <p>
 * {@code YANGDB_EMBED_PROVIDER} names the provider; unset means {@code search_by_text} is not offered. Providers:
 * <ul>
 *     <li>{@code bedrock}: {@link BedrockEmbeddingClient}. {@code YANGDB_EMBED_MODEL} (default
 *     {@value BedrockEmbeddingClient#DEFAULT_MODEL}), {@code YANGDB_EMBED_DIMENSIONS} (default
 *     {@value BedrockEmbeddingClient#DEFAULT_DIMENSIONS}), {@code YANGDB_EMBED_REGION} or else {@code AWS_REGION}.
 *     Credentials come from the AWS SDK's default chain only.</li>
 * </ul>
 * A new provider adds its {@code case} here (see {@link EmbeddingClient}).
 */
public final class EmbeddingClients {
    public static final String PROVIDER = "YANGDB_EMBED_PROVIDER";
    public static final String MODEL = "YANGDB_EMBED_MODEL";
    public static final String DIMENSIONS = "YANGDB_EMBED_DIMENSIONS";
    public static final String REGION = "YANGDB_EMBED_REGION";

    private EmbeddingClients() {
    }

    /**
     * @param env the environment ({@code System.getenv()} in the server)
     * @return the configured client, or null when no provider is set
     * @throws IllegalArgumentException for an unknown provider or a setting the provider refuses
     */
    public static EmbeddingClient fromEnvironment(Map<String, String> env) {
        String provider = value(env, PROVIDER, null);
        if (provider == null) {
            return null;
        }
        switch (provider.trim().toLowerCase()) {
            case "bedrock":
                String region = value(env, REGION, value(env, "AWS_REGION", null));
                if (region == null) {
                    throw new IllegalArgumentException("YANGDB_EMBED_PROVIDER=bedrock needs YANGDB_EMBED_REGION or AWS_REGION");
                }
                String dimensions = value(env, DIMENSIONS, String.valueOf(BedrockEmbeddingClient.DEFAULT_DIMENSIONS));
                int dim;
                try {
                    dim = Integer.parseInt(dimensions.trim());
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("YANGDB_EMBED_DIMENSIONS is not a number: " + dimensions);
                }
                return BedrockEmbeddingClient.withDefaultCredentials(region.trim(),
                        value(env, MODEL, BedrockEmbeddingClient.DEFAULT_MODEL).trim(), dim);
            default:
                throw new IllegalArgumentException("Unknown YANGDB_EMBED_PROVIDER '" + provider + "'; supported: bedrock");
        }
    }

    private static String value(Map<String, String> env, String name, String fallback) {
        String value = env.get(name);
        return value == null || value.trim().isEmpty() ? fallback : value;
    }
}
