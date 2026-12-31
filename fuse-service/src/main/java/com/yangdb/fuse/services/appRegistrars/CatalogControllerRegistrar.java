package com.yangdb.fuse.services.appRegistrars;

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

import com.yangdb.fuse.dispatcher.ontology.IndexProviderFactory;
import com.yangdb.fuse.dispatcher.urlSupplier.AppUrlSupplier;
import com.yangdb.fuse.executor.materialized.MaterializedEntities;
import com.yangdb.fuse.logging.Route;
import com.yangdb.fuse.model.execution.plan.descriptors.OntologyDescriptor;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.schema.IndexProvider;
import com.yangdb.fuse.model.schema.MaterializedStatus;
import com.yangdb.fuse.model.transport.ContentResponse;
import com.yangdb.fuse.model.transport.Status;
import com.yangdb.fuse.rendering.SVGGraphRenderer;
import com.yangdb.fuse.services.controllers.CatalogController;
import com.yangdb.fuse.services.controllers.StandardQueryController;
import org.jooby.Jooby;
import org.jooby.Request;
import org.jooby.Response;
import org.jooby.Result;
import org.jooby.Results;

import java.io.File;
import java.util.List;
import java.util.Optional;

import static org.jooby.Status.NOT_FOUND;
import static org.jooby.Status.OK;

public class CatalogControllerRegistrar extends AppControllerRegistrarBase<CatalogController> {
    //region Constructors
    public CatalogControllerRegistrar() {
        super(CatalogController.class);
    }
    //endregion

    //region AppControllerRegistrarBase Implementation
    @Override
    public void register(Jooby app, AppUrlSupplier appUrlSupplier) {
        /** create new ontology*/
        app.post("/fuse/catalog/ontology"
                ,req -> {
                    Route.of("postPage").write();
                    Ontology ontology = req.body(Ontology.class);
                    req.set(Ontology.class, ontology);
                    ContentResponse<Ontology> response = this.getController(app).addOntology(ontology);
                    return Results.with(response, response.status().getStatus());
                });

        /** get available ontologies*/
        app.get("/fuse/catalog/ontology"
                ,req -> {
                    ContentResponse<List<Ontology>> response = this.getController(app).getOntologies();
                    return Results.with(response, response.status().getStatus());
                });

        /** get the ontology by id */
        app.get("/fuse/catalog/ontology/:id"
                ,req -> {
                    ContentResponse response = this.getController(app).getOntology(req.param("id").value());
                    return Results.with(response, response.status().getStatus());
                });

        /** get the ontology by id */
        app.get("/fuse/catalog/ontology/:id/visualize",
                     (req,resp) -> API.dataView(app,req,resp,this));

        /** register an index provider: how an ontology's types map onto indices (ROADMAP F21). Register it before
         *  the ontology is initialised, loaded or queried; it replaces one with the same "ontology". */
        app.post("/fuse/catalog/indexProvider"
                ,req -> {
                    Route.of("postIndexProvider").write();
                    IndexProvider provider = req.body(IndexProvider.class);
                    IndexProvider added;
                    try {
                        // F51.1: an unknown mapping kind, a bad Filter query or a too-new provider is refused (400)
                        added = app.require(IndexProviderFactory.class).add(provider);
                    } catch (FuseError.FuseErrorException e) {
                        return Results.with(e.getError(), 400).type("application/json");
                    }
                    ContentResponse<IndexProvider> response = ContentResponse.Builder.<IndexProvider>builder(Status.CREATED, Status.BAD_REQUEST)
                            .data(Optional.of(added)).compose();
                    return Results.with(response, response.status().getStatus());
                });

        /** get the index provider of an ontology (registered, or none: then the engine generates one) */
        app.get("/fuse/catalog/indexProvider/:id"
                ,req -> {
                    Optional<IndexProvider> provider = app.require(IndexProviderFactory.class).get(req.param("id").value());
                    ContentResponse<IndexProvider> response = ContentResponse.Builder.<IndexProvider>builder(Status.OK, Status.NOT_FOUND)
                            .data(provider).compose();
                    return Results.with(response, response.status().getStatus());
                });

        /** F51.3: build, refresh, read the status of or drop a materialized entity of an index provider. A run goes on
         *  in OpenSearch after the answer (202). Off unless fuse.materialized.enabled is set (403). */
        app.post("/fuse/catalog/indexProvider/:id/materialized/:entity"
                ,req -> API.materialized(app, req, Status.ACCEPTED, MaterializedEntities::build));
        app.post("/fuse/catalog/indexProvider/:id/materialized/:entity/refresh"
                ,req -> API.materialized(app, req, Status.ACCEPTED, MaterializedEntities::refresh));
        app.get("/fuse/catalog/indexProvider/:id/materialized/:entity"
                ,req -> API.materialized(app, req, Status.OK, MaterializedEntities::status));
        app.delete("/fuse/catalog/indexProvider/:id/materialized/:entity"
                ,req -> API.materialized(app, req, Status.OK, (entities, ontology, entity) ->
                        entities.drop(ontology, entity, req.param("force").isSet() && req.param("force").booleanValue())));

        /** get available schemas **/
        app.get("/fuse/catalog/schema"
                ,req -> {
                    ContentResponse<List<String>> response = this.getController(app).getSchemas();
                    return Results.with(response, response.status().getStatus());
                });

        app.get("/fuse/catalog/schema/:id",
                req -> {
                    ContentResponse response = this.getController(app).getSchema(req.param("id").value());
                    return Results.with(response, response.status().getStatus());
                });
    }

    /** a call on one materialized entity: (ontology, entity) -> its status */
    interface MaterializedCall {
        MaterializedStatus run(MaterializedEntities entities, String ontology, String entity);
    }

    public static class API {
        static Result materialized(Jooby app, Request req, Status done, MaterializedCall call) {
            Route.of("materialized").write();
            MaterializedEntities entities = app.require(MaterializedEntities.class);
            if (!entities.isEnabled()) {
                return Results.with(new FuseError("Materialized entity", "building materialized entities is off on this engine: set "
                        + MaterializedEntities.ENABLED + " = true"), Status.FORBIDDEN.getStatus()).type("application/json");
            }
            try {
                MaterializedStatus status = call.run(entities, req.param("id").value(), req.param("entity").value());
                return Results.with(ContentResponse.Builder.<MaterializedStatus>builder(done, done).data(Optional.of(status)).compose(),
                        done.getStatus());
            } catch (FuseError.FuseErrorException e) {
                return Results.with(e.getError(), StandardQueryController.pageFailureStatus(e.getError()).getStatus()).type("application/json");
            }
        }

        /**
         * print an SVG representation of the data
         * @param app
         * @param req
         * @param resp
         * @param controller
         * @return
         * @throws Throwable
         */
        public static Object dataView(Jooby app, Request req, Response resp, CatalogControllerRegistrar controller) throws Throwable {

            Route.of("getCatalogOntologyVisualization").write();

            ContentResponse<Ontology> ontology = controller.getController(app).getOntology(req.param("id").value());
            String dotGraph = OntologyDescriptor.printGraph(ontology.getData());
            File file = SVGGraphRenderer.render(ontology.getData().getOnt(), dotGraph);
            ContentResponse<File> compose = ContentResponse.Builder.<File>builder(Status.OK, Status.NOT_FOUND)
                    .data(file)
                    .compose();
            return RegistrarsUtils.withImg(req,resp,compose);
        }


    }

    //endregion
}
