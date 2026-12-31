package com.yangdb.fuse.services.controllers;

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

import com.yangdb.fuse.dispatcher.driver.QueryDriver;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.resourceInfo.QueryResourceInfo;
import com.yangdb.fuse.model.transport.ContentResponse;
import com.yangdb.fuse.model.transport.CreateJsonQueryRequest;
import com.yangdb.fuse.model.transport.CreateQueryRequest;
import com.yangdb.fuse.model.transport.CreatePageRequest;
import com.yangdb.fuse.model.transport.ExecuteStoredQueryRequest;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateSubgraphCursorRequest;
import com.yangdb.fuse.model.transport.cursor.SubgraphRank;
import org.junit.Before;
import org.junit.Test;

import java.util.Optional;

import static com.yangdb.fuse.model.transport.Status.BAD_REQUEST;
import static com.yangdb.fuse.model.transport.Status.CONFLICT;
import static com.yangdb.fuse.model.transport.Status.CREATED;
import static com.yangdb.fuse.model.transport.Status.INTERNAL_SERVER_ERROR;
import static com.yangdb.fuse.model.transport.Status.NOT_FOUND;
import static com.yangdb.fuse.model.transport.Status.OK;
import static com.yangdb.fuse.model.transport.Status.UNPROCESSABLE_ENTITY;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Q39: the status the create routes (POST /cypher, POST /:lang) answer when the driver reports an error. A query the
 * translator refuses is the caller's error (400); every other error stays 500.
 */
public class StandardQueryControllerRefusalStatusTest {
    private QueryDriver driver;
    private StandardQueryController controller;

    @Before
    public void setUp() {
        driver = mock(QueryDriver.class);
        controller = new StandardQueryController(driver, null, null);
    }

    private static Optional<QueryResourceInfo> failed(FuseError error) {
        return Optional.of(new QueryResourceInfo().error(error));
    }

    @Test
    public void testRefusedJsonQueryIsBadRequestWithItsError() {
        CreateJsonQueryRequest request = new CreateJsonQueryRequest("q", "q", "cypher", "MATCH (p:Person) RETURN zzz", "Dragons", (CreateCursorRequest) null);
        when(driver.create(request)).thenReturn(failed(new FuseError.Refusal("Invalid Cypher query", "Variable `zzz` not defined")));
        ContentResponse<QueryResourceInfo> response = controller.create(request);
        assertEquals(BAD_REQUEST, response.status());
        assertEquals("Variable `zzz` not defined", response.getData().getError().getErrorDescription());
    }

    @Test
    public void testOtherJsonQueryErrorStaysInternalServerError() {
        CreateJsonQueryRequest request = new CreateJsonQueryRequest("q", "q", "cypher", "MATCH (p:Person) RETURN p", "Dragons", (CreateCursorRequest) null);
        when(driver.create(request)).thenReturn(failed(new FuseError("Query", "the planner failed")));
        assertEquals(INTERNAL_SERVER_ERROR, controller.create(request).status());
    }

    @Test
    public void testRefusedV1QueryIsBadRequest() {
        CreateQueryRequest request = new CreateQueryRequest("q", "q", com.yangdb.fuse.model.query.Query.Builder.instance().withOnt("Dragons").build());
        when(driver.create(request)).thenReturn(failed(new FuseError.Refusal("Invalid Cypher query", "refused")));
        assertEquals(BAD_REQUEST, controller.create(request).status());
    }

    @Test
    public void testRefusedBudgetIsUnprocessableOnCreateAndCreateAndFetch() {
        CreateJsonQueryRequest request = new CreateJsonQueryRequest("q", "q", "cypher", "MATCH (p:Person) RETURN p", "Dragons", (CreateCursorRequest) null);
        when(driver.create(request)).thenReturn(failed(new FuseError.Unprocessable("traversal budget", "traversal budget exceeded: maxNodes=3 at hop 'A'")));
        assertEquals(UNPROCESSABLE_ENTITY, controller.create(request).status());
        ContentResponse<QueryResourceInfo> fetched = controller.createAndFetch(request);
        assertEquals(UNPROCESSABLE_ENTITY, fetched.status());
        assertEquals("traversal budget exceeded: maxNodes=3 at hop 'A'", fetched.getData().getError().getErrorDescription());

        CreateQueryRequest v1 = new CreateQueryRequest("q", "q", com.yangdb.fuse.model.query.Query.Builder.instance().withOnt("Dragons").build());
        when(driver.create(v1)).thenReturn(failed(new FuseError.Unprocessable("traversal budget", "over budget")));
        assertEquals(UNPROCESSABLE_ENTITY, controller.createAndFetch(v1).status());
    }

    /** Q120: the id belongs to another caller's query */
    @Test
    public void testTakenQueryIdIsConflictOnEveryCreateRoute() {
        FuseError taken = new FuseError.Conflict("Query", "The query id[q] is taken by another caller: use another id");
        CreateJsonQueryRequest request = new CreateJsonQueryRequest("q", "q", "cypher", "MATCH (p:Person) RETURN p", "Dragons", (CreateCursorRequest) null);
        when(driver.create(request)).thenReturn(failed(taken));
        assertEquals(CONFLICT, controller.create(request).status());
        ContentResponse<QueryResourceInfo> fetched = controller.createAndFetch(request);
        assertEquals(CONFLICT, fetched.status());
        assertEquals(taken.getErrorDescription(), fetched.getData().getError().getErrorDescription());

        CreateQueryRequest v1 = new CreateQueryRequest("q", "q", com.yangdb.fuse.model.query.Query.Builder.instance().withOnt("Dragons").build());
        when(driver.create(v1)).thenReturn(failed(taken));
        assertEquals(CONFLICT, controller.createAndFetch(v1).status());

        ExecuteStoredQueryRequest call = new ExecuteStoredQueryRequest();
        when(driver.call(call)).thenReturn(failed(taken));
        assertEquals(CONFLICT, controller.callAndFetch(call).status());
    }

    @Test
    public void testRefusalStatusIsUnprocessableForABudgetBadRequestForARefusalElseTheFallback() {
        assertEquals(UNPROCESSABLE_ENTITY, StandardQueryController.refusalStatus(new FuseError.Unprocessable("b", "d"), INTERNAL_SERVER_ERROR));
        assertEquals(BAD_REQUEST, StandardQueryController.refusalStatus(new FuseError.Refusal("b", "d"), INTERNAL_SERVER_ERROR));
        assertEquals(INTERNAL_SERVER_ERROR, StandardQueryController.refusalStatus(new FuseError("b", "d"), INTERNAL_SERVER_ERROR));
        assertEquals(CREATED, StandardQueryController.refusalStatus(new QueryResourceInfo(), CREATED));
        assertEquals(CREATED, StandardQueryController.refusalStatus(null, CREATED));
    }

    @Test
    public void testSuccessfulQueryIsCreated() {
        CreateJsonQueryRequest request = new CreateJsonQueryRequest("q", "q", "cypher", "MATCH (p:Person) RETURN p", "Dragons", (CreateCursorRequest) null);
        when(driver.create(request)).thenReturn(Optional.of(new QueryResourceInfo(null, "/fuse/query/q", "q", "/fuse/query/q/cursor")));
        assertEquals(CREATED, controller.create(request).status());
    }

    @Test
    public void testRefusedQueryIsStillBadRequestAfterCreateAndFetch() {
        CreateJsonQueryRequest request = new CreateJsonQueryRequest("q", "q", "cypher", "MATCH (p:Person) RETURN zzz", "Dragons", (CreateCursorRequest) null);
        when(driver.create(request)).thenReturn(failed(new FuseError.Refusal("Invalid Cypher query", "refused")));
        assertEquals(BAD_REQUEST, controller.createAndFetch(request).status());
    }

    @Test
    public void testBadRankIsBadRequestBeforeTheQueryIsCreated() {
        CreateCursorRequest cursor = new CreateSubgraphCursorRequest(new CreatePageRequest(10))
                .withRank(new SubgraphRank(2.0, null, null));
        CreateJsonQueryRequest request = new CreateJsonQueryRequest("q", "q", "cypher", "MATCH (p:Person) RETURN p", "Dragons", cursor);
        ContentResponse<QueryResourceInfo> response = controller.createAndFetch(request);
        assertEquals(BAD_REQUEST, response.status());
        assertTrue(response.getData().getError().getErrorDescription().startsWith("rank.decay"));
        verify(driver, never()).create(any(CreateJsonQueryRequest.class));

        CreateQueryRequest v1 = new CreateQueryRequest("q", "q", com.yangdb.fuse.model.query.Query.Builder.instance().withOnt("Dragons").build(),
                new CreateSubgraphCursorRequest(new CreatePageRequest(10)).withRank(new SubgraphRank(null, null, 0)));
        assertEquals(BAD_REQUEST, controller.createAndFetch(v1).status());
        verify(driver, never()).create(any(CreateQueryRequest.class));
    }

    private ContentResponse<Object> runV1(Optional<Object> answer) {
        com.yangdb.fuse.model.query.Query query = com.yangdb.fuse.model.query.Query.Builder.instance().withOnt("Dragons").build();
        when(driver.run(any(com.yangdb.fuse.model.query.Query.class), anyInt(), anyString())).thenReturn(answer);
        return controller.runV1Query(query, 10, "paths");
    }

    /** Q55: POST /query/v1/run answered 201 for an error that was not a refusal; now 500 (the route keeps 400/422 for refusals) */
    @Test
    public void testRunV1ErrorIsInternalServerErrorNotCreated() {
        ContentResponse<Object> response = runV1(Optional.of(new FuseError("Query", "failed building the cursor request paths")));
        assertEquals(INTERNAL_SERVER_ERROR, response.status());
        assertEquals("failed building the cursor request paths", ((FuseError) response.getData()).getErrorDescription());
        assertEquals(INTERNAL_SERVER_ERROR, runV1(Optional.empty()).status());
    }

    @Test
    public void testRunV1RefusalIsBadRequestAndRefusedBudgetUnprocessable() {
        assertEquals(BAD_REQUEST, runV1(Optional.of(new FuseError.Refusal("Invalid query", "refused"))).status());
        assertEquals(UNPROCESSABLE_ENTITY, runV1(Optional.of(new FuseError.Unprocessable("traversal budget", "over budget"))).status());
    }

    @Test
    public void testRunV1FirstPageIsCreated() {
        assertEquals(CREATED, runV1(Optional.of(new QueryResourceInfo(null, "/fuse/query/q", "q", "/fuse/query/q/cursor"))).status());
    }

    private ContentResponse<Object> nextPage(Object answer) {
        when(driver.getNextPageData(eq("q"), any(), anyInt(), anyBoolean())).thenReturn(Optional.ofNullable(answer));
        return controller.fetchNextPage("q", Optional.of("1"), 10, true);
    }

    /** Q55: GET .../nextPageData answered 200 for every error; a later page over budget now is 422, as the first page (Q53) */
    @Test
    public void testNextPageOverBudgetIsUnprocessableAsTheFirstPage() {
        ContentResponse<Object> response = nextPage(new QueryResourceInfo().error(
                new FuseError.Unprocessable("traversal budget", "traversal budget exceeded: maxNodes=3 at hop 'A'")));
        assertEquals(UNPROCESSABLE_ENTITY, response.status());
        assertEquals("traversal budget exceeded: maxNodes=3 at hop 'A'", ((QueryResourceInfo) response.getData()).getError().getErrorDescription());
        assertEquals(BAD_REQUEST, nextPage(new QueryResourceInfo().error(new FuseError.Refusal("b", "refused"))).status());
    }

    @Test
    public void testNextPageErrorsAreNotFoundConflictOrInternalServerError() {
        assertEquals(NOT_FOUND, nextPage(new QueryResourceInfo().error(new FuseError.NotFound("Query", "not found"))).status());
        assertEquals(CONFLICT, nextPage(new QueryResourceInfo().error(new FuseError.Conflict("Query", "interrupted"))).status());
        assertEquals(INTERNAL_SERVER_ERROR, nextPage(new QueryResourceInfo().error(new FuseError("Query", "boom"))).status());
        assertEquals(INTERNAL_SERVER_ERROR, nextPage(new FuseError("Query", "boom")).status());
        assertEquals(NOT_FOUND, nextPage(null).status());
    }

    @Test
    public void testNextPageRowsAreOk() {
        assertEquals(OK, nextPage("rows").status());
    }
}
