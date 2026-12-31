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
import com.yangdb.fuse.dispatcher.ontology.IndexProviderFactory;
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.mapping.api.MappingAssistant;
import com.yangdb.fuse.mapping.api.RegisterResult;
import com.yangdb.fuse.mapping.api.ValidateRequest;
import com.yangdb.fuse.mapping.api.ValidationReport;
import com.yangdb.fuse.services.controllers.CatalogController;
import com.yangdb.fuse.services.controllers.DataLoaderController;
import com.yangdb.fuse.mapping.api.PluginInfo;
import com.yangdb.fuse.mapping.api.R2rmlRequest;
import com.yangdb.fuse.mapping.api.SuggestRequest;
import com.yangdb.fuse.mapping.api.Suggestion;
import com.yangdb.fuse.mapping.core.DefaultMappingAssistant;
import com.yangdb.fuse.mapping.core.MappingPlugins;
import com.yangdb.fuse.mapping.evidence.OpenSearchEvidenceSource;
import com.yangdb.fuse.mapping.r2rml.R2rmlImporter;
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
 *   <li>{@code POST /fuse/mapping/r2rml}: an ontology and index provider from an R2RML or RML mapping (F48);</li>
 *   <li>{@code POST /fuse/mapping/validate}: the checks' findings for a pair, given or registered (F32.2);</li>
 *   <li>{@code POST /fuse/mapping/register}: validate, then register and initialise; refused (409) on an error unless
 *   forced;</li>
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

        /* the pair an R2RML or RML mapping describes, to validate and register like a suggestion (F48) */
        app.post(BASE + "/r2rml", req -> {
            R2rmlRequest request = req.body(R2rmlRequest.class);
            try {
                Suggestion suggestion = new R2rmlImporter(new OpenSearchEvidenceSource(app.require(Client.class))).read(request);
                ContentResponse<Suggestion> response = ContentResponse.Builder.<Suggestion>builder(Status.OK, Status.BAD_REQUEST)
                        .data(Optional.of(suggestion)).compose();
                return Results.with(response, response.status().getStatus());
            } catch (IllegalArgumentException e) {
                return Results.with(new FuseError("R2RML import refused", e.getMessage()), 400).type("application/json");
            }
        });

        /* check a pair against the data: the body's ontology and index provider, or the pair registered as "registered" */
        app.post(BASE + "/validate", req -> {
            ValidateRequest request = req.body(ValidateRequest.class);
            try {
                resolveRegistered(app, request);
                ValidationReport report = assistant(app).validate(request.ontology, request.indexProvider, request.settings);
                ContentResponse<ValidationReport> response = ContentResponse.Builder.<ValidationReport>builder(Status.OK, Status.BAD_REQUEST)
                        .data(Optional.of(report)).compose();
                return Results.with(response, response.status().getStatus());
            } catch (IllegalArgumentException e) {
                return Results.with(new FuseError("Mapping validation failed", e.getMessage()), 400).type("application/json");
            }
        });

        /* validate, then (no errors, or force) register the ontology and the index provider, and initialise */
        app.post(BASE + "/register", req -> {
            ValidateRequest request = req.body(ValidateRequest.class);
            try {
                if (request.ontology == null || request.indexProvider == null) {
                    throw new IllegalArgumentException("give the ontology and the index provider to register");
                }
                ValidationReport report = assistant(app).validate(request.ontology, request.indexProvider, request.settings);
                if (!report.ok && !request.force) {
                    RegisterResult refused = new RegisterResult(report, false, false, "not registered: " + report.errors
                            + " error(s); fix them, or register with force");
                    return Results.with(ContentResponse.Builder.<RegisterResult>builder(Status.OK, Status.BAD_REQUEST)
                            .data(Optional.of(refused)).compose(), 409);
                }
                // the provider first: a provider the engine refuses (F51.1) registers nothing
                app.require(IndexProviderFactory.class).add(request.indexProvider);
                app.require(CatalogController.class).addOntology(request.ontology);
                boolean initialized = false;
                if (request.init) {
                    app.require(DataLoaderController.class).init(request.ontology.getOnt());
                    initialized = true;
                }
                RegisterResult done = new RegisterResult(report, true, initialized, "registered " + request.ontology.getOnt()
                        + (report.ok ? "" : " with " + report.errors + " error(s), forced"));
                ContentResponse<RegisterResult> response = ContentResponse.Builder.<RegisterResult>builder(Status.CREATED, Status.BAD_REQUEST)
                        .data(Optional.of(done)).compose();
                return Results.with(response, response.status().getStatus());
            } catch (IllegalArgumentException e) {
                return Results.with(new FuseError("Mapping registration failed", e.getMessage()), 400).type("application/json");
            } catch (FuseError.FuseErrorException e) {
                // F51.1: the index provider breaks a rule every engine applies (an unknown mapping kind, a bad filter)
                return Results.with(e.getError(), 400).type("application/json");
            }
        });

        app.get(BASE + "/plugins", req -> {
            List<PluginInfo> plugins = MappingPlugins.installed().describe();
            ContentResponse<List<PluginInfo>> response = ContentResponse.Builder.<List<PluginInfo>>builder(Status.OK, Status.NOT_FOUND)
                    .data(Optional.of(plugins)).compose();
            return Results.with(response, response.status().getStatus());
        });
    }

    /** a request naming a registered pair gets that pair */
    private static void resolveRegistered(Jooby app, ValidateRequest request) {
        if (request.registered == null || request.registered.isEmpty()) return;
        request.ontology = app.require(OntologyProvider.class).get(request.registered)
                .orElseThrow(() -> new IllegalArgumentException("no ontology " + request.registered + " is registered"));
        request.indexProvider = app.require(IndexProviderFactory.class).get(request.registered)
                .orElseThrow(() -> new IllegalArgumentException("no index provider is registered for " + request.registered
                        + ": the engine generates one; nothing to check"));
    }

    /** an assistant over the engine's OpenSearch client, with the installed plugins */
    static MappingAssistant assistant(Jooby app) {
        return new DefaultMappingAssistant(MappingPlugins.installed(), new OpenSearchEvidenceSource(app.require(Client.class)));
    }
}
