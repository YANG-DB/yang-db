package com.yangdb.fuse.services.auth;


/*-
 * #%L
 * fuse-service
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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Hides secrets in the configuration {@code GET /fuse/internal/config} answers (F1a): every value whose key matches
 * {@code password|secret|passwordHash|token|key} (any case) is replaced, whole sub-trees included.
 */
public final class ConfigRedaction {
    public static final String REDACTED = "*****";
    private static final Pattern SECRET_KEY = Pattern.compile("(?i).*(password|secret|passwordhash|token|key).*");

    private ConfigRedaction() {
    }

    public static boolean isSecretKey(String key) {
        return key != null && SECRET_KEY.matcher(key).matches();
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> redact(Map<String, ?> config) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, ?> entry : config.entrySet()) {
            out.put(entry.getKey(), isSecretKey(entry.getKey()) ? REDACTED : redactValue(entry.getValue()));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Object redactValue(Object value) {
        if (value instanceof Map) return redact((Map<String, ?>) value);
        if (value instanceof List) {
            List<Object> out = new ArrayList<>();
            for (Object item : (List<Object>) value) out.add(redactValue(item));
            return out;
        }
        return value;
    }
}
