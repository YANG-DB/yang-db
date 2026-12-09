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

import java.security.Principal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Who made a request: a user from the config (basic auth) or an API key. Put on the request by {@link AuthFilter}.
 */
public final class AuthPrincipal implements Principal {
    public static final String BASIC = "basic";
    public static final String API_KEY = "api_key";
    /**
     * the request local the filter puts the principal under
     */
    public static final String REQUEST_KEY = "fuse.auth.principal";

    private final String name;
    private final Role role;
    private final String type;
    private final String keyId;

    public AuthPrincipal(String name, Role role, String type, String keyId) {
        this.name = name;
        this.role = role;
        this.type = type;
        this.keyId = keyId;
    }

    @Override
    public String getName() {
        return name;
    }

    public Role getRole() {
        return role;
    }

    public String getType() {
        return type;
    }

    public String getKeyId() {
        return keyId;
    }

    /**
     * the answer of {@code GET /fuse/auth/whoami}
     */
    public Map<String, Object> describe() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("name", name);
        out.put("role", role.label());
        out.put("type", type);
        if (keyId != null) out.put("keyId", keyId);
        return out;
    }

    @Override
    public String toString() {
        return type + ":" + name + "(" + role.label() + ")";
    }
}
