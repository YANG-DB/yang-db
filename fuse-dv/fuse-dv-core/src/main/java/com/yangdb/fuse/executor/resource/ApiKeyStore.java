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

import java.util.List;
import java.util.Optional;

/**
 * Where API keys live (F1a). The engine's implementation is {@link SystemIndexApiKeyStore} ({@code fuse_system});
 * keys are kept there even when {@code fuse.resources.durable} is off.
 */
public interface ApiKeyStore {
    Optional<ApiKeyRecord> get(String id);

    /**
     * stores a new key; false if a key with that id exists
     */
    boolean create(ApiKeyRecord key);

    /**
     * every key, revoked and expired ones included, newest first
     */
    List<ApiKeyRecord> list();

    /**
     * marks the key revoked (the document stays, for audit); false if there is no such key
     */
    boolean revoke(String id, long at);

    /**
     * records when the key was last used
     */
    void touch(String id, long at);
}
