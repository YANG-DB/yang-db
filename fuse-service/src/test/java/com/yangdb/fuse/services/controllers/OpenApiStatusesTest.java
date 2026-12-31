package com.yangdb.fuse.services.controllers;

/*-
 * #%L
 * fuse-service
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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.dispatcher.driver.CursorDriver;
import com.yangdb.fuse.dispatcher.driver.PageDriver;
import com.yangdb.fuse.dispatcher.driver.QueryDriver;
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.dispatcher.resource.CursorInterruptedException;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.resourceInfo.CursorResourceInfo;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.resourceInfo.PageResourceInfo;
import com.yangdb.fuse.model.resourceInfo.StoreResourceInfo;
import com.yangdb.fuse.model.resourceInfo.QueryResourceInfo;
import com.yangdb.fuse.model.transport.CreateJsonQueryRequest;
import com.yangdb.fuse.model.transport.CreatePageRequest;
import com.yangdb.fuse.model.transport.ExecuteStoredQueryRequest;
import com.yangdb.fuse.model.transport.Status;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.services.auth.AuthSettings;
import com.yangdb.fuse.services.auth.RouteRoles;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * F12 (spec work items 2 and 3): the statuses the distribution's OpenAPI spec documents are the ones the controllers
 * and the auth filter answer. Each check calls the controller (its driver mocked) and compares the status it returns
 * with the spec's.
 */
public class OpenApiStatusesTest {
    private static final String SPEC = "distribution/resources/assembly/Dragons/public/assets/swagger/openapi.json";
    private static final List<String> METHODS = Arrays.asList("get", "post", "put", "delete", "patch");
    private static final String[] QUERY_CREATE = {"/query", "/query/v1", "/query/cypher", "/query/sparql",
            "/query/graphQL", "/query/{id}"};
    private static final String[][] RUNS = {{"get", "/query/cypher/run"}, {"post", "/query/cypher/run"},
            {"get", "/query/graphQL/run"}, {"post", "/query/graphQL/run"}, {"get", "/query/{lang}/run"},
            {"post", "/query/{lang}/run"}};
    private static final String CURSOR = "/query/{id}/cursor";
    private static final String PAGE = "/query/{id}/cursor/{cursorId}/page";
    private static final String NEXT_PAGE = "/query/{queryId}/cursor/{cursorId}/nextPageData";
    private static JsonNode spec;

    @BeforeClass
    public static void readSpec() throws IOException {
        spec = new ObjectMapper().readTree(Paths.get("..").toAbsolutePath().normalize().resolve(SPEC).toFile());
    }

    private static JsonNode operation(String method, String path) {
        JsonNode op = spec.path("paths").path(path).path(method);
        Assert.assertFalse(method + " " + path + " is not in the spec", op.isMissingNode());
        return op;
    }

    private static TreeSet<Integer> documented(String method, String path) {
        TreeSet<Integer> codes = new TreeSet<>();
        operation(method, path).path("responses").fieldNames().forEachRemaining(code -> codes.add(Integer.parseInt(code)));
        return codes;
    }

    /** the one 2xx the spec documents */
    private static int success(String method, String path) {
        List<Integer> found = new ArrayList<>();
        for (int code : documented(method, path)) {
            if (code >= 200 && code < 300) {
                found.add(code);
            }
        }
        Assert.assertEquals(method + " " + path + ": " + found, 1, found.size());
        return found.get(0);
    }

    private static void assertSuccess(Status answered, String method, String path) {
        Assert.assertEquals(method + " " + path, answered.getStatus(), success(method, path));
    }

    private static void assertDocuments(Status answered, String method, String path) {
        Assert.assertTrue(method + " " + path + " does not document " + answered.getStatus(),
                documented(method, path).contains(answered.getStatus()));
    }

    private static Optional<QueryResourceInfo> failed(FuseError error) {
        return Optional.of(new QueryResourceInfo().error(error));
    }

    private static CreateJsonQueryRequest jsonRequest() {
        return new CreateJsonQueryRequest("q", "q", "cypher", "MATCH (p) RETURN p", "Dragons", (CreateCursorRequest) null);
    }

    /** Q92: an ontology whose name can't be a file name */
    @Test
    public void testAddOntologyDocumentsTheControllersRefusal() {
        OntologyProvider ontologies = mock(OntologyProvider.class);
        when(ontologies.add(any(Ontology.class))).thenThrow(new FuseError.FuseErrorException(new FuseError.Refusal("Ontology error", "bad name")));
        Status refused = new StandardCatalogController(ontologies, null).addOntology(new Ontology()).status();
        Assert.assertEquals(Status.BAD_REQUEST, refused);
        assertDocuments(refused, "post", "/catalog/ontology");
    }

    @Test
    public void testQueryCreateRoutesDocument201AndTheControllersRefusals() {
        QueryDriver driver = mock(QueryDriver.class);
        StandardQueryController controller = new StandardQueryController(driver, null, null);
        when(driver.create(any(CreateJsonQueryRequest.class))).thenReturn(Optional.of(new QueryResourceInfo()));
        Status created = controller.create(jsonRequest()).status();
        when(driver.create(any(CreateJsonQueryRequest.class))).thenReturn(failed(new FuseError.Refusal("Invalid", "bad")));
        Status refused = controller.create(jsonRequest()).status();
        when(driver.create(any(CreateJsonQueryRequest.class))).thenReturn(failed(new FuseError.Unprocessable("budget", "over")));
        Status unprocessable = controller.create(jsonRequest()).status();
        when(driver.create(any(CreateJsonQueryRequest.class))).thenReturn(failed(new FuseError("Query", "failed")));
        Status failed = controller.create(jsonRequest()).status();
        when(driver.create(any(CreateJsonQueryRequest.class))).thenReturn(failed(new FuseError.Conflict("Query", "taken")));
        Status taken = controller.create(jsonRequest()).status();
        for (String path : QUERY_CREATE) {
            assertSuccess(created, "post", path);
            assertDocuments(taken, "post", path);
            assertDocuments(refused, "post", path);
            assertDocuments(unprocessable, "post", path);
            assertDocuments(failed, "post", path);
        }
    }

    @Test
    public void testCallRouteDocuments201AndTheTakenId() {
        QueryDriver driver = mock(QueryDriver.class);
        when(driver.call(any(ExecuteStoredQueryRequest.class))).thenReturn(Optional.of(new QueryResourceInfo()));
        StandardQueryController controller = new StandardQueryController(driver, null, null);
        assertSuccess(controller.callAndFetch(new ExecuteStoredQueryRequest()).status(), "post", "/query/call");
        when(driver.call(any(ExecuteStoredQueryRequest.class))).thenReturn(failed(new FuseError.Conflict("Query", "taken")));
        assertDocuments(controller.callAndFetch(new ExecuteStoredQueryRequest()).status(), "post", "/query/call");
    }

    @Test
    public void testRunRoutesDocument201AndTheControllersRefusals() {
        QueryDriver driver = mock(QueryDriver.class);
        StandardQueryController controller = new StandardQueryController(driver, null, null);
        when(driver.run(anyString(), anyString(), anyString(), anyInt(), anyString())).thenReturn(Optional.of("rows"));
        when(driver.runSparql(anyString(), anyString(), anyInt(), anyString())).thenReturn(Optional.of("rows"));
        when(driver.run(any(Query.class), anyInt(), anyString())).thenReturn(Optional.of("rows"));
        for (String[] run : RUNS) {
            assertSuccess(controller.run("q", "cypher", "Dragons", 10, "paths").status(), run[0], run[1]);
        }
        assertSuccess(controller.runSparql("q", "Dragons", 10, "paths").status(), "get", "/query/sparql/run");
        assertSuccess(controller.runSparql("q", "Dragons", 10, "paths").status(), "post", "/query/sparql/run");
        assertSuccess(controller.runV1Query(new Query(), 10, "paths").status(), "post", "/query/v1/run");

        // the /run routes answer a refusal in the body's data with its status (RegistrarsUtils.with, runV1)
        for (FuseError error : new FuseError[]{new FuseError.Refusal("Invalid", "bad"),
                new FuseError.Unprocessable("budget", "over"), new FuseError("Query", "failed")}) {
            when(driver.run(any(Query.class), anyInt(), anyString())).thenReturn(Optional.of(error));
            Status status = StandardQueryController.refusalStatus(error, Status.INTERNAL_SERVER_ERROR);
            Assert.assertEquals(status, controller.runV1Query(new Query(), 10, "paths").status());
            assertDocuments(status, "post", "/query/v1/run");
            for (String[] run : RUNS) {
                assertDocuments(status, run[0], run[1]);
            }
            assertDocuments(status, "get", "/query/sparql/run");
            assertDocuments(status, "post", "/query/sparql/run");
        }
    }

    @Test
    public void testNextPageDataDocumentsTheControllersFailures() {
        QueryDriver driver = mock(QueryDriver.class);
        StandardQueryController controller = new StandardQueryController(driver, null, null);
        when(driver.getNextPageData(anyString(), any(), anyInt(), anyBoolean())).thenReturn(Optional.of("rows"));
        assertSuccess(controller.fetchNextPage("q", Optional.of("1"), 10, true).status(), "get", NEXT_PAGE);
        when(driver.getNextPageData(anyString(), any(), anyInt(), anyBoolean())).thenReturn(Optional.empty());
        assertDocuments(controller.fetchNextPage("q", Optional.of("1"), 10, true).status(), "get", NEXT_PAGE);
        for (FuseError error : new FuseError[]{new FuseError.NotFound("Query", "none"), new FuseError.Conflict("Query", "state"),
                new FuseError.Refusal("Invalid", "bad"), new FuseError.Unprocessable("budget", "over"), new FuseError("Query", "failed")}) {
            when(driver.getNextPageData(anyString(), any(), anyInt(), anyBoolean())).thenReturn(Optional.of(new QueryResourceInfo().error(error)));
            assertDocuments(controller.fetchNextPage("q", Optional.of("1"), 10, true).status(), "get", NEXT_PAGE);
        }
    }

    @Test
    public void testCursorCreateDocuments201AndTheControllersFailures() {
        CursorDriver driver = mock(CursorDriver.class);
        StandardCursorController controller = new StandardCursorController(driver);
        when(driver.create(anyString(), any())).thenReturn(Optional.of(new CursorResourceInfo()));
        assertSuccess(controller.create("q", null).status(), "post", CURSOR);
        for (FuseError error : new FuseError[]{new FuseError.NotFound("Query", "none"), new FuseError.Conflict("Query", "state"),
                new FuseError.Refusal("Invalid", "bad"), new FuseError("Query", "failed")}) {
            when(driver.create(anyString(), any())).thenReturn(Optional.of(new CursorResourceInfo().error(error)));
            assertDocuments(controller.create("q", null).status(), "post", CURSOR);
        }
    }

    @Test
    public void testPageCreateDocuments201AndTheControllersFailures() {
        PageDriver driver = mock(PageDriver.class);
        StandardPageController controller = new StandardPageController(driver);
        CreatePageRequest request = new CreatePageRequest();
        when(driver.create(anyString(), anyString(), anyInt())).thenReturn(Optional.of(new PageResourceInfo()));
        assertSuccess(controller.create("q", "1", request).status(), "post", PAGE);
        when(driver.create(anyString(), anyString(), anyInt())).thenReturn(Optional.empty());
        // Q56: an unknown or expired query or cursor is 404
        when(driver.getInfo(anyString(), anyString())).thenReturn(Optional.empty());
        Assert.assertEquals(404, controller.create("q", "1", request).status().getStatus());
        assertDocuments(controller.create("q", "1", request).status(), "post", PAGE);
        // no page on a cursor that is there: 500
        when(driver.getInfo(anyString(), anyString())).thenReturn(Optional.of(new StoreResourceInfo("/page", null, Collections.emptyList())));
        Assert.assertEquals(500, controller.create("q", "1", request).status().getStatus());
        assertDocuments(controller.create("q", "1", request).status(), "post", PAGE);
        when(driver.create(anyString(), anyString(), anyInt())).thenThrow(new CursorInterruptedException("q", "1", "lost"));
        assertDocuments(controller.create("q", "1", request).status(), "post", PAGE);
        PageDriver overBudget = mock(PageDriver.class);
        when(overBudget.create(anyString(), anyString(), anyInt()))
                .thenThrow(new BudgetExceededException(new BudgetBreach(TraversalBudget.MAX_NODES, 3, "A")));
        assertDocuments(new StandardPageController(overBudget).create("q", "1", request).status(), "post", PAGE);
        // Q87: a missing index is 400
        PageDriver missingIndex = mock(PageDriver.class);
        when(missingIndex.create(anyString(), anyString(), anyInt()))
                .thenThrow(new FuseError.FuseErrorException(new FuseError.Refusal("Missing index", "index flight does not exist")));
        Status refused = new StandardPageController(missingIndex).create("q", "1", request).status();
        Assert.assertEquals(400, refused.getStatus());
        assertDocuments(refused, "post", PAGE);
    }

    @Test
    public void testPageListDocuments404ForAnUnknownCursor() {
        // Q57: the list route answers 404 for an unknown cursor (the driver has no page store)
        PageDriver driver = mock(PageDriver.class);
        when(driver.getInfo(anyString(), anyString())).thenReturn(Optional.empty());
        Status answered = new StandardPageController(driver).getInfo("q", "1").status();
        Assert.assertEquals(404, answered.getStatus());
        assertDocuments(answered, "get", PAGE);
    }

    @Test
    public void testProjectionReadAndAggregateDocumentTheUnknownQuery() {
        int notFound = com.yangdb.fuse.services.appRegistrars.QueryControllerRegistrar.API.projectionNotFound("q")
                .status().get().value();
        Assert.assertEquals(404, notFound);
        for (String path : new String[]{"/query/{queryId}/projection", "/query/{queryId}/projection/aggregate"}) {
            Assert.assertTrue("get " + path + " does not document " + notFound, documented("get", path).contains(notFound));
        }
    }

    @Test
    public void testDeletesDocument202AndNotFound() {
        QueryDriver queries = mock(QueryDriver.class);
        CursorDriver cursors = mock(CursorDriver.class);
        PageDriver pages = mock(PageDriver.class);
        when(queries.delete(anyString())).thenReturn(Optional.of(true));
        when(cursors.delete(anyString(), anyString())).thenReturn(Optional.of(true));
        when(pages.delete(anyString(), anyString(), anyString())).thenReturn(Optional.of(true));
        assertSuccess(new StandardQueryController(queries, null, null).delete("q").status(), "delete", "/query/{id}");
        assertSuccess(new StandardCursorController(cursors).delete("q", "1").status(), "delete", CURSOR + "/{cursorId}");
        assertSuccess(new StandardPageController(pages).delete("q", "1", "2").status(), "delete", PAGE + "/{pageId}");
        // nothing deleted: the controllers' failure status
        assertDocuments(new StandardQueryController(mock(QueryDriver.class), null, null).delete("q").status(), "delete", "/query/{id}");
        assertDocuments(new StandardCursorController(mock(CursorDriver.class)).delete("q", "1").status(), "delete", CURSOR + "/{cursorId}");
        assertDocuments(new StandardPageController(mock(PageDriver.class)).delete("q", "1", "2").status(), "delete", PAGE + "/{pageId}");
    }

    /** 401 on every route the auth filter guards, 403 on the admin ones, neither on an open one (default open paths) */
    @Test
    public void testAuthStatusesFollowTheRouteRoles() {
        RouteRoles roles = new RouteRoles(AuthSettings.DEFAULT_OPEN_PATHS);
        for (Iterator<Map.Entry<String, JsonNode>> paths = spec.path("paths").fields(); paths.hasNext(); ) {
            Map.Entry<String, JsonNode> path = paths.next();
            String concrete = "/fuse" + path.getKey().replaceAll("\\{[^}]+}", "x");
            for (String method : METHODS) {
                if (!path.getValue().has(method)) {
                    continue;
                }
                RouteRoles.Access access = roles.required(method.toUpperCase(), concrete);
                TreeSet<Integer> codes = documented(method, path.getKey());
                String route = method + " " + path.getKey() + " (" + access + ")";
                Assert.assertEquals(route, access != RouteRoles.Access.OPEN, codes.contains(401));
                Assert.assertEquals(route, access == RouteRoles.Access.ADMIN, codes.contains(403));
            }
        }
    }

    /** every error status refers to the shared responses, and they to the one Error schema */
    @Test
    public void testEveryErrorStatusUsesTheSharedErrorSchema() {
        JsonNode error = spec.at("/components/schemas/Error/properties");
        for (String field : new String[]{"errorCode", "errorDescription", "budget", "limit", "hop"}) {
            Assert.assertTrue("Error." + field, error.has(field));
        }
        int operations = 0;
        for (Iterator<Map.Entry<String, JsonNode>> paths = spec.path("paths").fields(); paths.hasNext(); ) {
            Map.Entry<String, JsonNode> path = paths.next();
            for (String method : METHODS) {
                if (!path.getValue().has(method)) {
                    continue;
                }
                operations++;
                TreeSet<Integer> codes = documented(method, path.getKey());
                Assert.assertTrue(method + " " + path.getKey() + " has no 500", codes.contains(500));
                for (int code : codes.tailSet(400)) {
                    String ref = operation(method, path.getKey()).path("responses").path(String.valueOf(code)).path("$ref").asText();
                    Assert.assertTrue(method + " " + path.getKey() + " " + code + ": " + ref, ref.startsWith("#/components/responses/"));
                    JsonNode shared = spec.at(ref.substring(1));
                    Assert.assertFalse(ref, shared.isMissingNode());
                    Assert.assertTrue(ref, shared.toString().contains("\"#/components/schemas/Error\""));
                }
            }
        }
        Assert.assertTrue(operations > 90);
    }
}
