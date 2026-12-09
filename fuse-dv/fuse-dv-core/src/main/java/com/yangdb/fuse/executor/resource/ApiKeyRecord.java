package com.yangdb.fuse.executor.resource;


/*-
 * #%L
 * fuse-dv-core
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

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * An API key as kept in {@code fuse_system} ({@code kind: api_key}, F1a): never the secret, only its SHA-256.
 * Times are epoch millis; {@code expires}, {@code revoked} and {@code lastUsed} are null when not set.
 */
public class ApiKeyRecord {
    public static final String NAME = "name";
    public static final String ROLE = "role";
    public static final String SECRET_HASH = "secretHash";
    public static final String CREATED = "created";
    public static final String CREATED_BY = "createdBy";
    public static final String EXPIRES = "expires";
    public static final String REVOKED = "revoked";
    public static final String LAST_USED = "lastUsed";

    private final String id;
    private final String name;
    private final String role;
    private final String secretHash;
    private final long created;
    private final String createdBy;
    private final Long expires;
    private final Long revoked;
    private final Long lastUsed;

    public ApiKeyRecord(String id, String name, String role, String secretHash, long created, String createdBy,
                        Long expires, Long revoked, Long lastUsed) {
        this.id = id;
        this.name = name;
        this.role = role;
        this.secretHash = secretHash;
        this.created = created;
        this.createdBy = createdBy;
        this.expires = expires;
        this.revoked = revoked;
        this.lastUsed = lastUsed;
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public String getRole() { return role; }
    public String getSecretHash() { return secretHash; }
    public long getCreated() { return created; }
    public String getCreatedBy() { return createdBy; }
    public Long getExpires() { return expires; }
    public Long getRevoked() { return revoked; }
    public Long getLastUsed() { return lastUsed; }

    /**
     * true when the key may be used at {@code now}: not revoked and not past its expiry
     */
    public boolean isActive(long now) {
        return revoked == null && (expires == null || now < expires);
    }

    public ApiKeyRecord withRevoked(long at) {
        return new ApiKeyRecord(id, name, role, secretHash, created, createdBy, expires, at, lastUsed);
    }

    public ApiKeyRecord withLastUsed(long at) {
        return new ApiKeyRecord(id, name, role, secretHash, created, createdBy, expires, revoked, at);
    }

    /**
     * the fields a listing shows: everything but the secret's hash
     */
    public Map<String, Object> describe() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", id);
        out.put(NAME, name);
        out.put(ROLE, role);
        out.put(CREATED, created);
        out.put(CREATED_BY, createdBy);
        if (expires != null) out.put(EXPIRES, expires);
        if (revoked != null) out.put(REVOKED, revoked);
        if (lastUsed != null) out.put(LAST_USED, lastUsed);
        out.put("active", isActive(System.currentTimeMillis()));
        return out;
    }
}
