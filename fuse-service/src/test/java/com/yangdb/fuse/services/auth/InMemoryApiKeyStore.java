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

import com.yangdb.fuse.executor.resource.ApiKeyRecord;
import com.yangdb.fuse.executor.resource.ApiKeyStore;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A key store for tests; counts lookups and lastUsed writes
 */
class InMemoryApiKeyStore implements ApiKeyStore {
    final Map<String, ApiKeyRecord> keys = new ConcurrentHashMap<>();
    final AtomicInteger gets = new AtomicInteger();
    final AtomicInteger touches = new AtomicInteger();

    @Override
    public Optional<ApiKeyRecord> get(String id) {
        gets.incrementAndGet();
        return Optional.ofNullable(keys.get(id));
    }

    @Override
    public boolean create(ApiKeyRecord key) {
        return keys.putIfAbsent(key.getId(), key) == null;
    }

    @Override
    public List<ApiKeyRecord> list() {
        return new ArrayList<>(keys.values());
    }

    @Override
    public boolean revoke(String id, long at) {
        ApiKeyRecord key = keys.get(id);
        if (key == null) return false;
        keys.put(id, key.withRevoked(at));
        return true;
    }

    @Override
    public void touch(String id, long at) {
        touches.incrementAndGet();
        keys.computeIfPresent(id, (k, v) -> v.withLastUsed(at));
    }
}
