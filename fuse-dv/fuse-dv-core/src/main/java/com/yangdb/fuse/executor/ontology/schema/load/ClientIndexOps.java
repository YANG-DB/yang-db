package com.yangdb.fuse.executor.ontology.schema.load;

/*-
 * #%L
 * fuse-dv-core
 * %%
 * Copyright (C) 2016 - 2021 The YangDb Graph Database Project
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

import org.opensearch.action.admin.indices.forcemerge.ForceMergeRequest;
import org.opensearch.action.admin.indices.refresh.RefreshRequest;
import org.opensearch.action.admin.indices.settings.get.GetSettingsRequest;
import org.opensearch.action.admin.indices.settings.get.GetSettingsResponse;
import org.opensearch.action.admin.indices.settings.put.UpdateSettingsRequest;
import org.opensearch.action.delete.DeleteRequest;
import org.opensearch.action.get.GetRequest;
import org.opensearch.action.get.GetResponse;
import org.opensearch.action.index.IndexRequest;
import org.opensearch.common.settings.Settings;
import org.opensearch.index.IndexNotFoundException;
import org.opensearch.transport.client.Client;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * {@link LoadProfile.IndexOps} over a client. While the profile is on, the original settings are kept in a document
 * of the {@value #MARKER_INDEX} index (id = the loaded index), deleted when they are restored. (A first version kept
 * them in the mapping {@code _meta}; CI showed a mapping update does not clear it.)
 */
public class ClientIndexOps implements LoadProfile.IndexOps {
    public static final String MARKER_INDEX = ".yangdb_load_profile";
    static final String REFRESH = "index.refresh_interval";
    static final String REPLICAS = "index.number_of_replicas";

    private final Client client;

    public ClientIndexOps(Client client) {
        this.client = client;
    }

    @Override
    public Optional<LoadProfile.Original> read(String index) {
        try {
            GetSettingsResponse response = client.admin().indices().getSettings(new GetSettingsRequest().indices(index)).actionGet();
            String refresh = response.getSetting(index, REFRESH);
            String replicas = response.getSetting(index, REPLICAS);
            return Optional.of(new LoadProfile.Original(refresh, replicas == null ? 1 : Integer.parseInt(replicas)));
        } catch (IndexNotFoundException e) {
            return Optional.empty();
        }
    }

    @Override
    public void apply(String index, LoadProfile.Original original) {
        Map<String, Object> marker = new HashMap<>();
        if (original.refreshInterval != null)
            marker.put("refresh_interval", original.refreshInterval);
        marker.put("replicas", original.replicas);
        client.index(new IndexRequest(MARKER_INDEX).id(index).source(marker)).actionGet();
        Settings.Builder profile = Settings.builder().put(REFRESH, "-1");
        if (original.replicas > 0)
            profile.put(REPLICAS, 0);
        updateSettings(index, profile.build());
    }

    @Override
    public Optional<LoadProfile.Original> marker(String index) {
        try {
            GetResponse response = client.get(new GetRequest(MARKER_INDEX, index)).actionGet();
            if (!response.isExists())
                return Optional.empty();
            Map<String, Object> values = response.getSourceAsMap();
            Object refresh = values.get("refresh_interval");
            Object replicas = values.get("replicas");
            return Optional.of(new LoadProfile.Original(refresh == null ? null : refresh.toString(),
                    replicas == null ? 1 : Integer.parseInt(replicas.toString())));
        } catch (IndexNotFoundException e) {
            return Optional.empty();
        }
    }

    @Override
    public void restore(String index, LoadProfile.Original original) {
        Settings.Builder back = Settings.builder().put(REPLICAS, original.replicas);
        if (original.refreshInterval == null)
            back.putNull(REFRESH);
        else
            back.put(REFRESH, original.refreshInterval);
        updateSettings(index, back.build());
        try {
            client.delete(new DeleteRequest(MARKER_INDEX, index)).actionGet();
        } catch (IndexNotFoundException e) {
            // no marker index, no marker
        }
    }

    @Override
    public void refresh(Collection<String> indices) {
        client.admin().indices().refresh(new RefreshRequest(indices.toArray(new String[0]))).actionGet();
    }

    @Override
    public void forceMerge(Collection<String> indices) {
        client.admin().indices().forceMerge(new ForceMergeRequest(indices.toArray(new String[0])).maxNumSegments(1)).actionGet();
    }

    private void updateSettings(String index, Settings settings) {
        client.admin().indices().updateSettings(new UpdateSettingsRequest(settings, index)).actionGet();
    }
}
