package com.yangdb.fuse.opensearch.client;

/*-
 * #%L
 * fuse-opensearch-client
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

import org.apache.hc.core5.http.HttpHeaders;
import org.apache.hc.core5.http.message.BasicHeader;
import org.opensearch.common.settings.Settings;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The engine's credentials towards OpenSearch (F1b): {@code opensearch.auth.*}, see docs/revival/F1_AUTH.md part 2.
 * <ul>
 *   <li>{@code opensearch.auth.type}: {@code none} (default, no credentials), {@code basic} or {@code sigv4};</li>
 *   <li>{@code basic}: {@code opensearch.auth.username} and {@code opensearch.auth.password} (from an environment
 *   variable, {@code ${?OPENSEARCH_PASSWORD}});</li>
 *   <li>{@code sigv4}: {@code opensearch.auth.region} and {@code opensearch.auth.service} ({@code es} for Amazon
 *   OpenSearch Service, {@code aoss} for Serverless); credentials come from the AWS SDK's default chain.</li>
 * </ul>
 * The values travel to {@link ClientFactory#remote} in its {@link Settings}; {@link #toString()} never shows the
 * password.
 */
public final class OpenSearchAuth {
    public static final String PREFIX = "opensearch.auth.";
    public static final String TYPE = PREFIX + "type";
    public static final String USERNAME = PREFIX + "username";
    public static final String PASSWORD = PREFIX + "password";
    public static final String REGION = PREFIX + "region";
    public static final String SERVICE = PREFIX + "service";
    static final String[] KEYS = {TYPE, USERNAME, PASSWORD, REGION, SERVICE};

    public enum Type { NONE, BASIC, SIGV4 }

    private final Type type;
    private final String username;
    private final String password;
    private final String region;
    private final String service;

    private OpenSearchAuth(Type type, String username, String password, String region, String service) {
        this.type = type;
        this.username = username;
        this.password = password;
        this.region = region;
        this.service = service;
    }

    /**
     * Copies the {@code opensearch.auth.*} keys present in a configuration (a Typesafe {@code Config}, a Commons
     * {@code Configuration}) into a map for {@link Settings.Builder#put(Map)}. Absent keys stay absent.
     */
    public static Map<String, String> keys(Predicate<String> hasPath, Function<String, String> getString) {
        Map<String, String> keys = new LinkedHashMap<>();
        for (String key : KEYS) {
            if (hasPath.test(key)) {
                String value = getString.apply(key);
                if (value != null) {
                    keys.put(key, value);
                }
            }
        }
        return keys;
    }

    /** Reads and checks the {@code opensearch.auth.*} keys; a missing or wrong value is an {@link IllegalArgumentException}. */
    public static OpenSearchAuth from(Settings settings) {
        String typeName = settings.get(TYPE, "none").trim().toLowerCase(Locale.ROOT);
        Type type;
        switch (typeName) {
            case "":
            case "none":
                return new OpenSearchAuth(Type.NONE, null, null, null, null);
            case "basic":
                type = Type.BASIC;
                break;
            case "sigv4":
                type = Type.SIGV4;
                break;
            default:
                throw new IllegalArgumentException(TYPE + " must be none, basic or sigv4, not '" + typeName + "'");
        }
        if (type == Type.BASIC) {
            String username = required(settings, USERNAME, type);
            String password = required(settings, PASSWORD, type);
            return new OpenSearchAuth(type, username, password, null, null);
        }
        String region = required(settings, REGION, type);
        String service = settings.get(SERVICE, "es").trim();
        if (!service.equals("es") && !service.equals("aoss")) {
            throw new IllegalArgumentException(SERVICE + " must be es (OpenSearch Service) or aoss (Serverless), not '"
                    + service + "'");
        }
        return new OpenSearchAuth(type, null, null, region, service);
    }

    private static String required(Settings settings, String key, Type type) {
        String value = settings.get(key);
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(TYPE + " = " + type.name().toLowerCase(Locale.ROOT) + " needs " + key);
        }
        return value;
    }

    public Type type() {
        return type;
    }

    String region() {
        return region;
    }

    String service() {
        return service;
    }

    /** The preemptive {@code Authorization: Basic} header (basic only). */
    BasicHeader basicHeader() {
        String token = Base64.getEncoder().encodeToString((username + ":" + password).getBytes(StandardCharsets.UTF_8));
        return new BasicHeader(HttpHeaders.AUTHORIZATION, "Basic " + token);
    }

    /** The type and the non-secret values only: safe to log. */
    @Override
    public String toString() {
        switch (type) {
            case BASIC:
                return "basic (user " + username + ")";
            case SIGV4:
                return "sigv4 (region " + region + ", service " + service + ")";
            default:
                return "none";
        }
    }
}
