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

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.yangdb.fuse.dispatcher.resource.store.SystemResourceKind;
import org.opensearch.action.DocWriteRequest;
import org.opensearch.action.get.GetResponse;
import org.opensearch.action.search.SearchResponse;
import org.opensearch.action.support.WriteRequest;
import org.opensearch.index.IndexNotFoundException;
import org.opensearch.index.engine.VersionConflictEngineException;
import org.opensearch.search.SearchHit;
import org.opensearch.search.sort.SortBuilders;
import org.opensearch.search.sort.SortOrder;
import org.opensearch.transport.client.Client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.opensearch.index.query.QueryBuilders.termQuery;

/**
 * API keys in {@code fuse_system}, document id {@code api_key:<id>}, {@code kind: api_key} (F1a). The client is
 * taken lazily, so an engine whose users are all in the config never touches the index for authentication.
 */
public class SystemIndexApiKeyStore implements ApiKeyStore {
    public static final String DOC_PREFIX = SystemResourceKind.API_KEY + ":";
    private final Provider<Client> clientProvider;

    @Inject
    public SystemIndexApiKeyStore(Provider<Client> clientProvider) {
        this.clientProvider = clientProvider;
    }

    private Client client() {
        return clientProvider.get();
    }

    static String docId(String id) {
        return DOC_PREFIX + id;
    }

    @Override
    public Optional<ApiKeyRecord> get(String id) {
        try {
            GetResponse response = client().prepareGet(PersistentResourceStore.SYSTEM, docId(id)).get();
            if (!response.isExists() || !SystemResourceKind.isExactly(response.getSource(), SystemResourceKind.API_KEY))
                return Optional.empty();
            return Optional.of(fromSource(id, response.getSource()));
        } catch (IndexNotFoundException e) {
            return Optional.empty();
        }
    }

    @Override
    public boolean create(ApiKeyRecord key) {
        Map<String, Object> source = new HashMap<>();
        source.put(SystemResourceKind.FIELD, SystemResourceKind.API_KEY);
        source.put(ApiKeyRecord.NAME, key.getName());
        source.put(ApiKeyRecord.ROLE, key.getRole());
        source.put(ApiKeyRecord.SECRET_HASH, key.getSecretHash());
        source.put(ApiKeyRecord.CREATED, key.getCreated());
        source.put(ApiKeyRecord.CREATED_BY, key.getCreatedBy());
        if (key.getExpires() != null) source.put(ApiKeyRecord.EXPIRES, key.getExpires());
        for (int attempt = 0; ; attempt++) {
            try {
                client().prepareIndex(PersistentResourceStore.SYSTEM).setId(docId(key.getId()))
                        .setOpType(DocWriteRequest.OpType.CREATE)
                        .setRefreshPolicy(WriteRequest.RefreshPolicy.IMMEDIATE)
                        .setSource(source).get();
                return true;
            } catch (VersionConflictEngineException e) {
                return false;
            } catch (IndexNotFoundException e) {
                if (attempt > 0) throw e;
                PersistentResourceStore.createSystemIndex(client());
            }
        }
    }

    @Override
    public List<ApiKeyRecord> list() {
        try {
            SearchResponse response = client().prepareSearch(PersistentResourceStore.SYSTEM)
                    .setQuery(termQuery(SystemResourceKind.FIELD, SystemResourceKind.API_KEY))
                    .addSort(SortBuilders.fieldSort(ApiKeyRecord.CREATED).order(SortOrder.DESC).unmappedType("long"))
                    .setSize(1000).get();
            List<ApiKeyRecord> keys = new ArrayList<>();
            for (SearchHit hit : response.getHits().getHits()) {
                keys.add(fromSource(hit.getId().substring(DOC_PREFIX.length()), hit.getSourceAsMap()));
            }
            return keys;
        } catch (IndexNotFoundException e) {
            return Collections.emptyList();
        }
    }

    @Override
    public boolean revoke(String id, long at) {
        Optional<ApiKeyRecord> key = get(id);
        if (!key.isPresent()) return false;
        if (key.get().getRevoked() == null) {
            client().prepareUpdate(PersistentResourceStore.SYSTEM, docId(id))
                    .setDoc(Collections.singletonMap(ApiKeyRecord.REVOKED, at))
                    .setRefreshPolicy(WriteRequest.RefreshPolicy.IMMEDIATE).get();
        }
        return true;
    }

    @Override
    public void touch(String id, long at) {
        client().prepareUpdate(PersistentResourceStore.SYSTEM, docId(id))
                .setDoc(Collections.singletonMap(ApiKeyRecord.LAST_USED, at)).get();
    }

    static ApiKeyRecord fromSource(String id, Map<String, Object> source) {
        return new ApiKeyRecord(id,
                str(source.get(ApiKeyRecord.NAME)),
                str(source.get(ApiKeyRecord.ROLE)),
                str(source.get(ApiKeyRecord.SECRET_HASH)),
                num(source.get(ApiKeyRecord.CREATED)) == null ? 0L : num(source.get(ApiKeyRecord.CREATED)),
                str(source.get(ApiKeyRecord.CREATED_BY)),
                num(source.get(ApiKeyRecord.EXPIRES)),
                num(source.get(ApiKeyRecord.REVOKED)),
                num(source.get(ApiKeyRecord.LAST_USED)));
    }

    private static String str(Object value) {
        return value == null ? null : value.toString();
    }

    private static Long num(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }
}
