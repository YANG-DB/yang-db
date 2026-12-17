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

/*-
 *
 * fuse-service
 * %%
 * Copyright (C) 2016 - 2019 yangdb   ------ www.yangdb.org ------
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
 *
 */

import com.yangdb.fuse.model.profile.ProfileScope;
import com.cedarsoftware.util.io.JsonWriter;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.graph.Graph;
import com.yangdb.fuse.dispatcher.urlSupplier.AppUrlSupplier;
import com.yangdb.fuse.executor.projection.ProjectionAggregator;
import com.yangdb.fuse.executor.projection.ProjectionProgressRegistry;
import com.yangdb.fuse.executor.projection.ProjectionReader;
import com.yangdb.fuse.executor.projection.SavedResultsStore;
import com.yangdb.fuse.model.transport.SavedResults;
import com.yangdb.fuse.logging.Route;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.execution.plan.descriptors.AsgQueryDescriptor;
import com.yangdb.fuse.model.execution.plan.descriptors.PlanWithCostDescriptor;
import com.yangdb.fuse.model.execution.plan.descriptors.QueryDescriptor;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.query.V1Spec;
import com.yangdb.fuse.model.query.V1TextPrinter;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.resourceInfo.QueryResourceInfo;
import com.yangdb.fuse.model.transport.*;
import com.yangdb.fuse.model.validation.ValidationResult;
import com.yangdb.fuse.rendering.SVGGraphRenderer;
import com.yangdb.fuse.services.controllers.QueryController;
import com.yangdb.fuse.services.controllers.StandardQueryController;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.GraphTraversal;
import org.jooby.Response;
import org.jooby.*;

import java.io.File;
import java.util.function.Supplier;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static com.yangdb.fuse.model.transport.cursor.CreateCursorRequest.getDefaultCursorRequestType;
import static com.yangdb.fuse.model.transport.Status.*;

public class QueryControllerRegistrar extends AppControllerRegistrarBase<QueryController> {
    /**
     * todo get this from application.conf
     */
    public static final int TIMEOUT = 1000 * 60 * 10;
    public static final int PAGE_SIZE = 1000;
    public static final String PAGE_SIZE_KEY = "pageSize";
    public static final String CURSOR_TYPE_KEY = "cursorType";
    public static final String QUERY_ID_KEY = "queryId";
    /** the query text parameter of the generic run route ({@code /fuse/query/<language>/run?query=...}) */
    public static final String QUERY_KEY = "query";

    //region Constructors
    public QueryControllerRegistrar() {
        super(QueryController.class);
    }
    //endregion

    //region AppControllerRegistrarBase Implementation
    @Override
    public void register(Jooby app, AppUrlSupplier appUrlSupplier) {
        /**
         * get the query store info
         * @return All queries in Query store information
         **/
        app.get(appUrlSupplier.queryStoreUrl(), req -> {
            Route.of("getQueryStore").write();
            return Results.with(this.getController(app).getInfo(), OK.getStatus());
        });

        /**
         * create a v1 query resource
         * @param  V1 Query Request
         * @return newly created query resource information
         **/
        app.post(appUrlSupplier.queryStoreUrl(),
                req -> API.postV1(app, req, this.getController(app)));

        /**  register graph API context **/
        graphApi(app, appUrlSupplier);

        /**  register V1 API context **/
        v1Context(app, appUrlSupplier);

        /**  register cypher API context **/
        cypherContext(app, appUrlSupplier);

        /**  register sparql API context **/
        sparqlContext(app, appUrlSupplier);

        /** call a query */
        app.post(appUrlSupplier.queryStoreUrl() + "/call", req -> API.call(app, req, this.getController(app)));

        /** call a query */
        app.get(appUrlSupplier.resourceUrl(":queryId", ":cursorId") + "/nextPageData",
                req -> API.nextPage(app, req, this));

        /** get the query info */
        app.get(appUrlSupplier.resourceUrl(":queryId"), req -> {
            Route.of("getQuery").write();

            ContentResponse response = this.getController(app).getInfo(req.param(QUERY_ID_KEY).value());
            return Results.with(response, response.status().getStatus());
        });

        /** delete a query */
        app.delete(appUrlSupplier.resourceUrl(":queryId"), req -> {
            Route.of("deleteQuery").write();
            ContentResponse response = this.getController(app).delete(req.param(QUERY_ID_KEY).value());
            app.require(ProjectionProgressRegistry.class).remove(req.param(QUERY_ID_KEY).value());
            return Results.with(response, response.status().getStatus());
        });

        /** read back a query's saved (projected) results, page by page (ROADMAP F22.1) */
        app.get(appUrlSupplier.resourceUrl(":queryId") + "/projection", req -> {
            Route.of("getProjection").write();
            return API.projection(app, req);
        });

        /** delete a query's saved (projected) results (ROADMAP F22.3) */
        app.delete(appUrlSupplier.resourceUrl(":queryId") + "/projection", req -> {
            Route.of("deleteProjection").write();
            return API.deleteProjection(app, req);
        });

        /** list the queries with saved results; delete those older than a duration (ROADMAP F22.3) */
        app.get(appUrlSupplier.baseUrl() + "/projection", req -> {
            Route.of("listProjections").write();
            return API.listProjections(app, req);
        });
        app.delete(appUrlSupplier.baseUrl() + "/projection", req -> {
            Route.of("expireProjections").write();
            return API.expireProjections(app, req);
        });

        /** aggregations over a query's saved (projected) results (ROADMAP F22.2) */
        app.get(appUrlSupplier.resourceUrl(":queryId") + "/projection/aggregate", req -> {
            Route.of("aggregateProjection").write();
            return API.aggregateProjection(app, req);
        });

        /** how far saving a query's results has got (ROADMAP F22.3) */
        app.get(appUrlSupplier.resourceUrl(":queryId") + "/projection/progress", req -> {
            Route.of("projectionProgress").write();
            return API.projectionProgress(app, req);
        });

        /** get the query verbose plan */
        app.get(appUrlSupplier.resourceUrl(":queryId") + "/planVerbose", req -> {
            ContentResponse response = this.getController(app).planVerbose(req.param(QUERY_ID_KEY).value());
            //temporary fix for json serialization of object graphs
            return Results.with(new ObjectMapper().writeValueAsString(response.getData()), response.status().getStatus())
                    .type("application/json");
        });
        /** get the print of the execution plan */
        app.get(appUrlSupplier.resourceUrl(":queryId") + "/plan/print", req -> API.planPrint(app, req, this));

        /** get the query v1*/
        app.get(appUrlSupplier.resourceUrl(":queryId") + "/v1", req -> {
            ContentResponse response = this.getController(app).getV1(req.param(QUERY_ID_KEY).value());
            return Results.with(response, response.status().getStatus());
        });

        /** profile the query by execution */
        app.get(appUrlSupplier.resourceUrl(":queryId") + "/profile",
                req -> API.profile(app, req, this));

        /** get the query v1 print*/
        app.get(appUrlSupplier.resourceUrl(":queryId") + "/print",
                req -> API.printQuery(app, req, this));

        /** get the query v1 print*/
        app.get(appUrlSupplier.resourceUrl(":queryId") + "/visualize",
                (req, resp) -> API.queryView(app, req, resp, this));


        /** view the asg query with d3 html*/
        app.get(appUrlSupplier.resourceUrl(":queryId") + "/asg/visualize",
                (req, resp) -> API.asgView(app, req, resp, this));


        /** get the asg query */
        app.get(appUrlSupplier.resourceUrl(":queryId") + "/asg", req -> {
            ContentResponse<AsgQuery> response = this.getController(app).getAsg(req.param(QUERY_ID_KEY).value());
            return Results.with(response, response.status().getStatus());
        });

        /** get the asg query */
        app.get(appUrlSupplier.resourceUrl(":queryId") + "/asg/json", req -> {
            ContentResponse<AsgQuery> response = this.getController(app).getAsg(req.param(QUERY_ID_KEY).value());
            return Results.json(response.getData());
        });

        /** get the asg query print*/
        app.get(appUrlSupplier.resourceUrl(":queryId") + "/asg/print",
                req -> API.printAsg(app, req, this));

        /** get the query plan execution */
        app.get(appUrlSupplier.resourceUrl(":queryId") + "/plan", req -> {
            ContentResponse response = this.getController(app).explain(req.param(QUERY_ID_KEY).value());
            //temporary fix for jason serialization of object graphs
            return Results.with(JsonWriter.objectToJson(response), response.status().getStatus());
        });

        /** get the query verbose plan */
        app.get(appUrlSupplier.resourceUrl(":queryId") + "/plan/json", req -> {
            ContentResponse response = this.getController(app).explain(req.param(QUERY_ID_KEY).value());
            return Results.json(response.getData());
        });

        /** get the query verbose plan */
        app.get(appUrlSupplier.resourceUrl(":queryId") + "/plan/graph",
                req -> API.planGraph(app, req, this));

        /** get the query verbose plan */
        app.get(appUrlSupplier.resourceUrl(":queryId") + "/plan/visualize",
                (req, resp) -> API.planView(app, req, resp, this));


    }

    private void cypherContext(Jooby app, AppUrlSupplier appUrlSupplier) {
        /** create a cypher query */
        app.post(appUrlSupplier.queryStoreUrl() + "/cypher", req -> API.postCypher(app, req, this.getController(app)));
        /** run a cypher query (support both get/post protocols)  */
        app.get(appUrlSupplier.queryStoreUrl() + "/cypher/run",( req,res) -> API.runCypher(app, req,res, this.getController(app)));
        app.post(appUrlSupplier.queryStoreUrl() + "/cypher/run", ( req,res) -> API.runCypher(app, req,res, this.getController(app)));
    }

    private void sparqlContext(Jooby app, AppUrlSupplier appUrlSupplier) {
        /** create a sparql query */
        app.post(appUrlSupplier.queryStoreUrl() + "/sparql", req -> API.postSparql(app, req, this.getController(app)));
        /** run a sparql query (support both get/post protocols) */
        app.get(appUrlSupplier.queryStoreUrl() + "/sparql/run", (req, res) -> API.runSparql(app, req, res, this.getController(app)));
        app.post(appUrlSupplier.queryStoreUrl() + "/sparql/run", (req, res) -> API.runSparql(app, req, res, this.getController(app)));
    }

    private void v1Context(Jooby app, AppUrlSupplier appUrlSupplier) {
        /** the V1 query JSON Schema (docs/spec/v1/query.schema.json) */
        app.get(appUrlSupplier.queryStoreUrl() + "/v1/schema", req -> API.schemaV1());

        /** print a v1 query as one line of text */
        app.post(appUrlSupplier.queryStoreUrl() + "/v1/print", req -> API.printV1(req));

        /** validate a v1 query */
        app.post(appUrlSupplier.queryStoreUrl() + "/v1/validate", req -> API.validateV1(app, req, this.getController(app)));

        /** get the plan from v1 query */
        app.post(appUrlSupplier.queryStoreUrl() + "/v1/plan", req -> API.plan(app, req, this.getController(app)));

        /** get the traversal from v1 query */
        app.post(appUrlSupplier.queryStoreUrl() + "/v1/traversal", req -> API.traversal(app, req, this.getController(app)));

        /** create a v1 query */
        app.post(appUrlSupplier.queryStoreUrl() + "/v1", req -> API.postV1(app, req, this.getController(app)));

        /** run a v1 query */
        app.post(appUrlSupplier.queryStoreUrl() + "/v1/run", (req, res) -> API.runV1(app, req, res, this.getController(app)));
    }

    private void graphApi(Jooby app, AppUrlSupplier appUrlSupplier) {
        app.get(appUrlSupplier.queryStoreUrl() + "/graph/api/findPath", req -> API.findPath(app, req, this.getController(app)));
        app.get(appUrlSupplier.queryStoreUrl() + "/graph/api/getVertex", req -> API.getVertex(app, req, this.getController(app)));
        app.get(appUrlSupplier.queryStoreUrl() + "/graph/api/getNeighbors", req -> API.getNeighbors(app, req, this.getController(app)));
    }
    //endregion


    public static class API {

        public static final String CYPHER = "cypher";
        public static final String SPARQL = "sparql";

        public static Result schemaV1() {
            Route.of("schemaV1").write();
            return Results.ok(V1Spec.querySchema()).type(MediaType.valueOf(V1Spec.SCHEMA_MEDIA_TYPE));
        }

        public static Result printV1(final Request req) throws Exception {
            Route.of("printV1").write();
            return Results.ok(V1TextPrinter.print(req.body(Query.class))).type(MediaType.plain);
        }

        public static Result validateV1(Jooby app, final Request req, QueryController controller) throws Exception {
            Route.of("validateAndRewriteQuery").write();

            Query query = req.body(Query.class);
            req.set(Query.class, query);
            ContentResponse<ValidationResult> response = controller.validate(query);

            return Results.json(response.getData());

        }

        public static Result findPath(Jooby app, final Request req, QueryController controller) {
            Route.of("findPath").write();

            req.set(ExecutionScope.class, new ExecutionScope(TIMEOUT));

            ContentResponse<Object> response = controller.findPath(
                    req.param(GlobalConstants.ONTOLOGY).value(),
                    req.param("sourceEntity").value(),
                    req.param("sourceId").value(),
                    req.param("targetEntity").value(),
                    req.param("targetId").value(),
                    req.param("relationType").value(),
                    req.param("maxHops").intValue());

            return Results.json(response.getData());

        }

        public static Result getVertex(Jooby app, final Request req, QueryController controller) {
            Route.of("getVertex").write();

            req.set(ExecutionScope.class, new ExecutionScope(TIMEOUT));

            ContentResponse<Object> response = controller.getVertex(
                    req.param(GlobalConstants.ONTOLOGY).value(),
                    req.param("type").value(),
                    req.param("id").value());

            return Results.json(response.getData());

        }

        public static Result getNeighbors(Jooby app, final Request req, QueryController controller) {
            Route.of("getNeighbors").write();

            req.set(ExecutionScope.class, new ExecutionScope(TIMEOUT));

            ContentResponse<Object> response = controller.getNeighbors(
                    req.param(GlobalConstants.ONTOLOGY).value(),
                    req.param("type").value(),
                    req.param("id").value());

            return Results.json(response.getData());

        }

        public static Result plan(Jooby app, final Request req, QueryController controller) throws Exception {
            Route.of("planByQuery").write();

            Query query = req.body(Query.class);
            req.set(Query.class, query);
            ContentResponse<PlanWithCost<Plan, PlanDetailedCost>> response = controller.plan(query);

            return Results.json(response.getData().toString());

        }

        public static Result traversal(Jooby app, final Request req, QueryController controller) throws Exception {
            Route.of("traversal").write();

            Query query = req.body(Query.class);
            req.set(Query.class, query);
            ContentResponse<GraphTraversal> response = controller.traversal(query);

            return Results.with(response.getData().explain().prettyPrint());

        }

        public static Result postV1(Jooby app, final Request req, QueryController controller) throws Exception {
            Route.of("postQuery").write();

            CreateQueryRequest createQueryRequest = req.body(CreateQueryRequest.class);
            req.set(CreateQueryRequest.class, createQueryRequest);
            req.set(PlanTraceOptions.class, createQueryRequest.getPlanTraceOptions());
            final long maxExecTime = createQueryRequest.getCreateCursorRequest() != null
                    ? createQueryRequest.getCreateCursorRequest().getMaxExecutionTime() : 0;
            req.set(ExecutionScope.class, new ExecutionScope(Math.max(maxExecTime, TIMEOUT)));

            ContentResponse<QueryResourceInfo> response = createQueryRequest.getCreateCursorRequest() == null ?
                    controller.create(createQueryRequest) :
                    controller.createAndFetch(createQueryRequest);

            return Results.with(response, response.status().getStatus());
        }

        /**
         * GET /fuse/query/{queryId}/projection?pageSize=&after=&page= : the rows saved by cursorType=projection, in
         * order. {@code after} is the {@code next} value of the previous page; {@code page} (1-based) jumps to a page.
         */
        public static Result projection(Jooby app, final Request req) {
            String queryId = req.param(QUERY_ID_KEY).value();
            try {
                int pageSize = req.param("pageSize").toOptional(Integer.class).orElse(ProjectionReader.DEFAULT_PAGE_SIZE);
                Long after = req.param("after").toOptional(Long.class).orElse(null);
                Integer page = req.param("page").toOptional(Integer.class).orElse(null);
                ProjectionPage data = app.require(ProjectionReader.class).read(queryId, pageSize, after, page);
                if (data.getTotal() == 0 && unknownQuery(app, queryId)) {
                    return projectionNotFound(queryId);
                }
                ContentResponse<ProjectionPage> response = ContentResponse.Builder.<ProjectionPage>builder(OK, NOT_FOUND)
                        .data(Optional.of(data))
                        .compose();
                return Results.with(response, OK.getStatus());
            } catch (IllegalArgumentException | IllegalStateException e) {
                ContentResponse<ProjectionPage> response = ContentResponse.Builder.<ProjectionPage>builder(BAD_REQUEST, BAD_REQUEST)
                        .error(new FuseError.FuseErrorException(new FuseError("Projection read error", e.getMessage())))
                        .compose();
                return Results.with(response, BAD_REQUEST.getStatus());
            }
        }

        /**
         * GET /fuse/query/{queryId}/projection/aggregate?tag=&field=&size= : per tag of the query, the saved rows it
         * appears in and the distinct elements it matched; with {@code field}, the field's most frequent values (and
         * statistics when it is numeric).
         */
        public static Result aggregateProjection(Jooby app, final Request req) {
            String queryId = req.param(QUERY_ID_KEY).value();
            try {
                String tag = req.param("tag").toOptional().orElse(null);
                String field = req.param("field").toOptional().orElse(null);
                int size = req.param("size").toOptional(Integer.class).orElse(ProjectionAggregator.DEFAULT_SIZE);
                ProjectionAggregation data = app.require(ProjectionAggregator.class).aggregate(queryId, tag, field, size);
                if (data.getTotal() == 0 && unknownQuery(app, queryId)) {
                    return projectionNotFound(queryId);
                }
                ContentResponse<ProjectionAggregation> response = ContentResponse.Builder.<ProjectionAggregation>builder(OK, NOT_FOUND)
                        .data(Optional.of(data))
                        .compose();
                return Results.with(response, OK.getStatus());
            } catch (IllegalArgumentException | IllegalStateException e) {
                ContentResponse<ProjectionAggregation> response = ContentResponse.Builder.<ProjectionAggregation>builder(BAD_REQUEST, BAD_REQUEST)
                        .error(new FuseError.FuseErrorException(new FuseError("Projection aggregation error", e.getMessage())))
                        .compose();
                return Results.with(response, BAD_REQUEST.getStatus());
            }
        }

        /**
         * a query id with no saved rows that the engine doesn't know (no query, saved or in memory, and no projection
         * running or done here): it never existed, was deleted or has expired
         */
        static boolean unknownQuery(Jooby app, String queryId) {
            return !app.require(com.yangdb.fuse.dispatcher.resource.store.ResourceStore.class).getQueryResource(queryId).isPresent()
                    && !app.require(ProjectionProgressRegistry.class).get(queryId).isPresent();
        }

        /** 404 on the projection read and aggregate routes, with the error where their 400s carry it */
        public static Result projectionNotFound(String queryId) {
            ContentResponse<Object> response = ContentResponse.Builder.builder(NOT_FOUND, NOT_FOUND)
                    .error(new FuseError.FuseErrorException(new FuseError.NotFound("Query", "query " + queryId
                            + " not found: it never existed, was deleted or has expired, and has no saved rows")))
                    .compose();
            return Results.with(response, NOT_FOUND.getStatus());
        }

        /** GET /fuse/query/{queryId}/projection/progress : state, rows, pages and errors of the query's projection; 404 when this engine has none */
        public static Result projectionProgress(Jooby app, final Request req) {
            String queryId = req.param(QUERY_ID_KEY).value();
            Optional<ProjectionProgress> data = app.require(ProjectionProgressRegistry.class).get(queryId);
            ContentResponse<ProjectionProgress> response = ContentResponse.Builder.<ProjectionProgress>builder(OK, NOT_FOUND)
                    .data(data)
                    .compose();
            return Results.with(response, data.isPresent() ? OK.getStatus() : NOT_FOUND.getStatus());
        }

        /** DELETE /fuse/query/{queryId}/projection : deletes the query's saved rows; answers how many */
        public static Result deleteProjection(Jooby app, final Request req) {
            String queryId = req.param(QUERY_ID_KEY).value();
            SavedResults.Deleted data = app.require(SavedResultsStore.class).delete(queryId);
            app.require(ProjectionProgressRegistry.class).remove(queryId);
            ContentResponse<SavedResults.Deleted> response = ContentResponse.Builder.<SavedResults.Deleted>builder(OK, NOT_FOUND)
                    .data(Optional.of(data))
                    .compose();
            return Results.with(response, OK.getStatus());
        }

        /** GET /fuse/projection?size=&ontology= : the queries with saved results, newest first */
        public static Result listProjections(Jooby app, final Request req) {
            try {
                int size = req.param("size").toOptional(Integer.class).orElse(SavedResultsStore.DEFAULT_SIZE);
                String ontology = req.param("ontology").toOptional().orElse(null);
                SavedResults data = app.require(SavedResultsStore.class).list(size, ontology);
                ContentResponse<SavedResults> response = ContentResponse.Builder.<SavedResults>builder(OK, NOT_FOUND)
                        .data(Optional.of(data))
                        .compose();
                return Results.with(response, OK.getStatus());
            } catch (IllegalArgumentException e) {
                return badRequest("Saved results error", e);
            }
        }

        /**
         * DELETE /fuse/projection?olderThan=7d&ontology= : deletes the saved rows of every query created more than
         * {@code olderThan} ago (of one ontology, or all). {@code olderThan} is required: there is no "delete all".
         */
        public static Result expireProjections(Jooby app, final Request req) {
            try {
                String olderThan = req.param("olderThan").toOptional().orElse(null);
                String ontology = req.param("ontology").toOptional().orElse(null);
                SavedResults.Deleted data = app.require(SavedResultsStore.class).deleteOlderThan(olderThan, ontology);
                // progress records of every ontology older than the cutoff go too: the registry doesn't know ontologies
                app.require(ProjectionProgressRegistry.class)
                        .removeFinishedBefore(System.currentTimeMillis() - SavedResultsStore.duration(olderThan).toMillis());
                // F35.2: saved result pages whose query ttl has passed go too (by their own expiry, not olderThan)
                expirePages(app.require(com.yangdb.fuse.dispatcher.resource.store.ResourceStore.class));
                ContentResponse<SavedResults.Deleted> response = ContentResponse.Builder.<SavedResults.Deleted>builder(OK, NOT_FOUND)
                        .data(Optional.of(data))
                        .compose();
                return Results.with(response, OK.getStatus());
            } catch (IllegalArgumentException e) {
                return badRequest("Saved results error", e);
            }
        }

        /** F35.2: deletes the expired saved pages; a failure is logged, the clean-up of saved results still answers */
        static long expirePages(com.yangdb.fuse.dispatcher.resource.store.ResourceStore store) {
            try {
                return store.deleteExpiredPages(System.currentTimeMillis());
            } catch (RuntimeException e) {
                org.slf4j.LoggerFactory.getLogger(QueryControllerRegistrar.class).warn("expired pages not deleted: {}", e.toString());
                return 0;
            }
        }

        /** F3: the query parameter that asks for the call's profile (docs/revival/F3_PROFILE.md) */
        public static final String PROFILE_KEY = "profile";
        static final String BAD_PARAMETER = "Bad parameter";

        /** whether the call asks for its profile: {@code profile=true}; absent or {@code false} is no; else refused */
        static boolean profileRequested(Request req) {
            if (!req.param(PROFILE_KEY).isSet()) {
                return false;
            }
            String value = req.param(PROFILE_KEY).value();
            if ("true".equalsIgnoreCase(value)) {
                return true;
            }
            if ("false".equalsIgnoreCase(value)) {
                return false;
            }
            throw new IllegalArgumentException("the profile parameter is true or false, not '" + value + "'");
        }

        /**
         * runs a call, profiled when asked: the response, an error one included, carries the profile of the call's own
         * work. Nothing of it is kept after the response.
         */
        static ContentResponse<Object> profiled(boolean profile, String call, Supplier<ContentResponse<Object>> run) {
            if (!profile) {
                return run.get();
            }
            ProfileScope scope = ProfileScope.open(call);
            ContentResponse<Object> response;
            try {
                response = run.get();
            } finally {
                scope.close();
            }
            response.setProfile(scope.toProfile());
            return response;
        }

        private static Result badRequest(String title, Exception e) {
            ContentResponse<Object> response = ContentResponse.Builder.builder(BAD_REQUEST, BAD_REQUEST)
                    .error(new FuseError.FuseErrorException(new FuseError(title, e.getMessage())))
                    .compose();
            return Results.with(response, BAD_REQUEST.getStatus());
        }

        public static Result postCypher(Jooby app, final Request req, QueryController controller) throws Exception {
            // the URL names the language, as on the generic /:lang route
            return postJsonQuery("postCypher", req, CreateQueryRequestMetadata.TYPE_CYPHERQL, controller);
        }

        public static Result postSparql(Jooby app, final Request req, QueryController controller) throws Exception {
            return postJsonQuery("postSparql", req, CreateQueryRequestMetadata.TYPE_SPARQL, controller);
        }

        /**
         * Runs a stateless V1 query and sends its first page. It sends the response itself: a {@code (req, rsp)}
         * handler's return value is discarded, and Jooby would go on to the generic {@code /:lang/run} route.
         */
        public static void runV1(Jooby app, final Request req, final Response resp, QueryController controller) throws Throwable {
            Route.of("runQuery").write();
            final boolean profile;
            try {
                profile = profileRequested(req);
            } catch (IllegalArgumentException e) {
                resp.send(badRequest(BAD_PARAMETER, e));
                return;
            }

            Query query = req.body(Query.class);
            req.set(Query.class, query);
            req.set(ExecutionScope.class, new ExecutionScope(TIMEOUT));

            ContentResponse<Object> response = profiled(profile, ProfileScope.RUN, () -> controller.runV1Query(query,
                    req.param(PAGE_SIZE_KEY).isSet() ? req.param(PAGE_SIZE_KEY).intValue() : PAGE_SIZE,
                    req.param(CURSOR_TYPE_KEY).isSet() ? req.param(CURSOR_TYPE_KEY).value() : getDefaultCursorRequestType()
            ));

            // Q53: a refusal (a refused budget) answers its 4xx; other errors keep the route's status
            resp.send(Results.with(response, StandardQueryController.refusalStatus(response.getData(), response.status()).getStatus()));
        }

        public static void runCypher(Jooby app, final Request req, final Response resp, QueryController controller) throws Throwable {
            // the cypher URL is the generic run route with the language fixed
            runJsonQuery("runCypher", req, resp, CYPHER, (query, ontology, pageSize, cursorType) ->
                    controller.run(query, CreateQueryRequestMetadata.TYPE_CYPHERQL, ontology, pageSize, cursorType));
        }

        public static void runSparql(Jooby app, final Request req, final Response resp, QueryController controller) throws Throwable {
            // runSparql keeps its own cursor choice (a logical-graph cursor), so it is not the generic run
            runJsonQuery("runSparql", req, resp, SPARQL, controller::runSparql);
        }

        /**
         * Creates a query from a {@link CreateJsonQueryRequest} body, and fetches its first page when the body asks for a
         * cursor.
         *
         * @param type when not null, the query language, overriding the body's {@code type}
         */
        public static Result postJsonQuery(String routeName, final Request req, String type, QueryController controller) throws Exception {
            Route.of(routeName).write();

            CreateJsonQueryRequest createQueryRequest = req.body(CreateJsonQueryRequest.class);
            if (type != null) {
                createQueryRequest.setType(type);
            }
            req.set(CreateJsonQueryRequest.class, createQueryRequest);
            req.set(PlanTraceOptions.class, createQueryRequest.getPlanTraceOptions());
            final long maxExecTime = createQueryRequest.getCreateCursorRequest() != null
                    ? createQueryRequest.getCreateCursorRequest().getMaxExecutionTime() : 0;
            req.set(ExecutionScope.class, new ExecutionScope(Math.max(maxExecTime, TIMEOUT)));

            ContentResponse<QueryResourceInfo> response = createQueryRequest.getCreateCursorRequest() == null ?
                    controller.create(createQueryRequest) :
                    controller.createAndFetch(createQueryRequest);

            return Results.with(response, response.status().getStatus());
        }

        /** runs a stateless query: (query text, ontology, page size, cursor type) to the first page */
        @FunctionalInterface
        public interface QueryRunner {
            ContentResponse<Object> run(String query, String ontology, int pageSize, String cursorType);
        }

        /**
         * Runs a stateless query and writes its first page. The query text is the {@code query} parameter, else the
         * {@code queryParam} parameter (e.g. {@code cypher}), else the request body.
         */
        public static void runJsonQuery(String routeName, final Request req, final Response resp, String queryParam, QueryRunner runner) throws Throwable {
            Route.of(routeName).write();
            final boolean profile;
            try {
                profile = profileRequested(req);
            } catch (IllegalArgumentException e) {
                resp.send(badRequest(BAD_PARAMETER, e));
                return;
            }

            Optional<String> query;
            if (req.param(QUERY_KEY).isSet()) {
                query = Optional.of(req.param(QUERY_KEY).value());
            } else if (queryParam != null && req.param(queryParam).isSet()) {
                query = Optional.of(req.param(queryParam).value());
            } else {
                query = Optional.of(req.body(String.class));
            }

            //verify query value exists
            query.orElseThrow(
                    () -> new FuseError.FuseErrorException(new FuseError("Request Error", "No query parameter found in request")));

            String ontology = req.param(GlobalConstants.ONTOLOGY).value();
            req.set(ExecutionScope.class, new ExecutionScope(TIMEOUT));

            ContentResponse<Object> response = profiled(profile, ProfileScope.RUN, () -> runner.run(query.get(), ontology,
                    req.param(PAGE_SIZE_KEY).isSet() ? req.param(PAGE_SIZE_KEY).intValue() : PAGE_SIZE,
                    req.param(CURSOR_TYPE_KEY).isSet() ? req.param(CURSOR_TYPE_KEY).value() : getDefaultCursorRequestType()
            ));

            RegistrarsUtils.with(req, resp, response);
        }

        public static Result call(Jooby app, Request req, QueryController controller) throws Exception {
            Route.of("callQuery").write();

            ExecuteStoredQueryRequest callQueryRequest = req.body(ExecuteStoredQueryRequest.class);
            req.set(ExecuteStoredQueryRequest.class, callQueryRequest);
            req.set(PlanTraceOptions.class, callQueryRequest.getPlanTraceOptions());
            final long maxExecTime = callQueryRequest.getCreateCursorRequest() != null
                    ? callQueryRequest.getCreateCursorRequest().getMaxExecutionTime() : 0;
            req.set(ExecutionScope.class, new ExecutionScope(Math.max(maxExecTime, TIMEOUT)));
            ContentResponse<QueryResourceInfo> response = controller.callAndFetch(callQueryRequest);

//            return with(req,response);
            return Results.with(response, response.status().getStatus());

        }

        /**
         * profile query execution
         *
         * @param app
         * @param req
         * @param registrar
         * @return
         * @throws Throwable
         */
        public static Object profile(Jooby app, Request req, QueryControllerRegistrar registrar) throws Throwable {
            Route.of("profile").write();
            String queryId = req.param(QUERY_ID_KEY).value();
            ContentResponse<Object> profile = registrar.getController(app).profile(queryId);
            return Results.with(profile, profile.status().getStatus());
        }

        public static Result nextPage(Jooby app, Request req, QueryControllerRegistrar registrar) {
            Route.of("nextPageData").write();
            final boolean profile;
            try {
                profile = profileRequested(req);
            } catch (IllegalArgumentException e) {
                return badRequest(BAD_PARAMETER, e);
            }
            ContentResponse<Object> page = profiled(profile, ProfileScope.PAGE, () -> registrar.getController(app)
                    .fetchNextPage(req.param(QUERY_ID_KEY).value(),
                            req.param("cursorId").toOptional(String.class),
                            req.param(PAGE_SIZE_KEY).intValue(),
                            req.param("deletePage").isSet() ? req.param("deletePage").booleanValue() : true));
            return Results.with(page, page.status().getStatus());

        }

        public static Result printAsg(Jooby app, Request req, QueryControllerRegistrar registrar) {
            ContentResponse<AsgQuery> response = registrar.getController(app).getAsg(req.param(QUERY_ID_KEY).value());
            String print = AsgQueryDescriptor.print(response.getData());
            ContentResponse<String> compose = ContentResponse.Builder.<String>builder(OK, NOT_FOUND)
                    .data(Optional.of(print))
                    .compose();
            return Results.with(compose, compose.status().getStatus());

        }

        public static Result planGraph(Jooby app, Request req, QueryControllerRegistrar registrar) {
            ContentResponse response = registrar.getController(app).explain(req.param(QUERY_ID_KEY).value());
            Boolean cycle = Boolean.valueOf(req.param("cycle").toOptional().orElse("true"));
            Graph<PlanWithCostDescriptor.GraphElement> graph = PlanWithCostDescriptor.graph((PlanWithCost<Plan, PlanDetailedCost>) response.getData(), cycle);
            Map<String, Set> map = new HashMap<>();
            map.put("nodes", graph.nodes());
            map.put("edges", graph.edges().stream().map(v -> new Object[]{v.nodeU(), v.nodeV()}).collect(Collectors.toSet()));
            return Results.json(map);
        }

        public static Result planPrint(Jooby app, Request req, QueryControllerRegistrar registrar) {
            ContentResponse<PlanWithCost<Plan, PlanDetailedCost>> response = registrar.getController(app).explain(req.param(QUERY_ID_KEY).value());
            String print = PlanWithCostDescriptor.print(response.getData(), true);
            ContentResponse<String> compose = ContentResponse.Builder.<String>builder(OK, NOT_FOUND)
                    .data(Optional.of(print))
                    .compose();
            return Results.with(compose, compose.status().getStatus());
        }

        public static Result printQuery(Jooby app, Request req, QueryControllerRegistrar registrar) {
            ContentResponse<Query> response = registrar.getController(app).getV1(req.param(QUERY_ID_KEY).value());
            String print = QueryDescriptor.print(response.getData());
            ContentResponse<String> compose = ContentResponse.Builder.<String>builder(OK, NOT_FOUND)
                    .data(Optional.of(print))
                    .compose();
            return Results.with(compose, compose.status().getStatus());

        }

        /**
         * print an SVG representation of the V1 query
         *
         * @param app
         * @param req
         * @param resp
         * @param registrar
         * @return
         * @throws Throwable
         */
        public static Object queryView(Jooby app, Request req, Response resp, QueryControllerRegistrar registrar) throws Throwable {
            String queryId = req.param(QUERY_ID_KEY).value();
            ContentResponse<Query> response = registrar.getController(app).getV1(queryId);
            String dotGraph = QueryDescriptor.printGraph(response.getData());
            File file = SVGGraphRenderer.render(queryId, dotGraph);
            ContentResponse<File> compose = ContentResponse.Builder.<File>builder(OK, NOT_FOUND)
                    .data(file)
                    .compose();
            return RegistrarsUtils.withImg(req, resp, compose);
        }

        /**
         * print an SVG representation of the ASG query
         *
         * @param app
         * @param req
         * @param resp
         * @param registrar
         * @return
         * @throws Throwable
         */
        public static Object asgView(Jooby app, Request req, Response resp, QueryControllerRegistrar registrar) throws Throwable {
            String queryId = req.param(QUERY_ID_KEY).value();
            ContentResponse<AsgQuery> response = registrar.getController(app).getAsg(queryId);
            String dotGraph = AsgQueryDescriptor.printGraph(response.getData());
            File file = SVGGraphRenderer.render(queryId, dotGraph);
            ContentResponse<File> compose = ContentResponse.Builder.<File>builder(OK, NOT_FOUND)
                    .data(file)
                    .compose();
            return RegistrarsUtils.withImg(req, resp, compose);
        }

        /**
         * print an SVG representation of the execution plan
         *
         * @param app
         * @param req
         * @param resp
         * @param registrar
         * @return
         * @throws Throwable
         */
        public static Object planView(Jooby app, Request req, Response resp, QueryControllerRegistrar registrar) throws Throwable {
            String queryId = req.param(QUERY_ID_KEY).value();
            ContentResponse<PlanWithCost<Plan, PlanDetailedCost>> response = registrar.getController(app).explain(req.param(QUERY_ID_KEY).value());
            String dotGraph = PlanWithCostDescriptor.printGraph(response.getData());
            File file = SVGGraphRenderer.render(queryId, dotGraph);
            ContentResponse<File> compose = ContentResponse.Builder.<File>builder(OK, NOT_FOUND)
                    .data(file)
                    .compose();
            return RegistrarsUtils.withImg(req, resp, compose);
        }

    }
}
