package com.yangdb.fuse.mapping.service;

/*-
 * #%L
 * fuse-extension-mapping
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

import com.yangdb.fuse.dispatcher.urlSupplier.AppUrlSupplier;
import com.yangdb.fuse.mapping.api.MappingAssistant;
import com.yangdb.fuse.mapping.api.PluginInfo;
import com.yangdb.fuse.mapping.api.SuggestRequest;
import com.yangdb.fuse.mapping.api.Suggestion;
import com.yangdb.fuse.mapping.core.DefaultMappingAssistant;
import com.yangdb.fuse.mapping.core.MappingPlugins;
import com.yangdb.fuse.mapping.evidence.OpenSearchEvidenceSource;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.transport.ContentResponse;
import com.yangdb.fuse.model.transport.Status;
import com.yangdb.fuse.services.appRegistrars.AppRegistrar;
import org.jooby.Jooby;
import org.jooby.Results;
import org.opensearch.transport.client.Client;

import java.util.List;
import java.util.Optional;

/**
 * The mapping assistant's routes (docs/spec/mapping/openapi.yaml):
 * <ul>
 *   <li>{@code POST /fuse/mapping/suggest}: a draft ontology and index provider for existing indices;</li>
 *   <li>{@code GET /fuse/mapping/plugins}: the rules, namers, checks and recommenders installed.</li>
 * </ul>
 */
public class MappingRegistrar implements AppRegistrar {
    public static final String BASE = "/fuse/mapping";

    @Override
    public void register(Jooby app, AppUrlSupplier appUrlSupplier) {
        app.post(BASE + "/suggest", req -> {
            SuggestRequest request = req.body(SuggestRequest.class);
            try {
                Suggestion suggestion = assistant(app).suggest(request);
                ContentResponse<Suggestion> response = ContentResponse.Builder.<Suggestion>builder(Status.OK, Status.BAD_REQUEST)
                        .data(Optional.of(suggestion)).compose();
                return Results.with(response, response.status().getStatus());
            } catch (IllegalArgumentException e) {
                return Results.with(new FuseError("Mapping suggestion failed", e.getMessage()), 400).type("application/json");
            }
        });

        app.get(BASE + "/plugins", req -> {
            List<PluginInfo> plugins = MappingPlugins.installed().describe();
            ContentResponse<List<PluginInfo>> response = ContentResponse.Builder.<List<PluginInfo>>builder(Status.OK, Status.NOT_FOUND)
                    .data(Optional.of(plugins)).compose();
            return Results.with(response, response.status().getStatus());
        });
    }

    /** an assistant over the engine's OpenSearch client, with the installed plugins */
    static MappingAssistant assistant(Jooby app) {
        return new DefaultMappingAssistant(MappingPlugins.installed(), new OpenSearchEvidenceSource(app.require(Client.class)));
    }
}
