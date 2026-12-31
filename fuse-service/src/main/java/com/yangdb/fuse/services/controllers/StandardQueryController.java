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

import com.google.inject.Inject;
import com.google.inject.name.Named;
import com.yangdb.fuse.dispatcher.driver.QueryDriver;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.execution.plan.planTree.PlanNode;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.resourceInfo.CursorResourceInfo;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.resourceInfo.PageResourceInfo;
import com.yangdb.fuse.model.resourceInfo.QueryResourceInfo;
import com.yangdb.fuse.model.resourceInfo.StoreResourceInfo;
import com.yangdb.fuse.model.transport.*;
import com.yangdb.fuse.model.transport.ContentResponse.Builder;
import com.yangdb.fuse.model.validation.ValidationResult;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.GraphTraversal;

import java.util.Collections;
import java.util.Optional;

import static com.yangdb.fuse.model.transport.Status.*;

/**
 * Created by lior.perry on 19/02/2017.
 */
public class StandardQueryController implements QueryController<QueryController,QueryDriver> {
    public static final String cursorControllerParameter = "StandardQueryController.@cursorController";
    public static final String pageControllerParameter = "StandardQueryController.@pageController";

    //region Constructors
    @Inject
    public StandardQueryController(
            QueryDriver driver,
            @Named(cursorControllerParameter) CursorController cursorController,
            @Named(pageControllerParameter) PageController pageController) {
        this.driver = driver;
        this.cursorController = cursorController;
        this.pageController = pageController;
    }
    //endregion

    //region QueryController Implementation
    @Override
    public ContentResponse<QueryResourceInfo> create(CreateQueryRequest request) {
        final Optional<QueryResourceInfo> created = driver().create(request);
        return Builder.<QueryResourceInfo>builder(CREATED, failureStatus(created))
                .data(created)
                .successPredicate(response -> response.getData() != null && response.getData().getError() == null)
                .compose();
    }

    /**
     * Q39: a query the engine refuses (a {@link FuseError.Refusal}) is the caller's error, 400; Q53: a refused traversal
     * budget (a {@link FuseError.Unprocessable}) is 422; Q120: an id another caller's query has (a
     * {@link FuseError.Conflict}) is 409; anything else is 500
     */
    static Status failureStatus(Optional<QueryResourceInfo> created) {
        final FuseError error = created.isPresent() ? created.get().getError() : null;
        return error instanceof FuseError.Conflict ? CONFLICT : refusalStatus(error, INTERNAL_SERVER_ERROR);
    }

    /** the status of a refusal: 422 for a {@link FuseError.Unprocessable}, 400 for another {@link FuseError.Refusal}, else {@code otherwise} */
    public static Status refusalStatus(Object error, Status otherwise) {
        return error instanceof FuseError.Unprocessable ? UNPROCESSABLE_ENTITY :
                error instanceof FuseError.Refusal ? BAD_REQUEST : otherwise;
    }

    /** the error an answer carries: the answer itself when it is a {@link FuseError}, a {@link QueryResourceInfo}'s error, else null */
    static FuseError errorOf(Object answer) {
        return answer instanceof FuseError ? (FuseError) answer :
                answer instanceof QueryResourceInfo ? ((QueryResourceInfo) answer).getError() : null;
    }

    /** Q55: the status of a failed page fetch, and of a materialized entity's call (F51.3): 404 for a {@link FuseError.NotFound}, 409 for a {@link FuseError.Conflict}, else {@link #refusalStatus} or 500 */
    public static Status pageFailureStatus(Object error) {
        return error instanceof FuseError.NotFound ? NOT_FOUND :
                error instanceof FuseError.Conflict ? CONFLICT :
                refusalStatus(error, INTERNAL_SERVER_ERROR);
    }

    protected QueryDriver driver() {
        return driver;
    }

    @Override
    public ContentResponse<QueryResourceInfo> create(CreateJsonQueryRequest request) {
        final Optional<QueryResourceInfo> created = driver().create(request);
        return Builder.<QueryResourceInfo>builder(CREATED, failureStatus(created))
                .data(created)
                .successPredicate(response -> response.getData() != null && response.getData().getError() == null)
                .compose();
    }

    @Override
    public ContentResponse<Object> runV1Query(Query query, int pageSize, String cursorType) {
        // Q55: an error is not 201: a refusal is 400 (422 for a refused budget), anything else 500
        final Optional<Object> answer = driver().run(query, pageSize, cursorType);
        return Builder.builder(CREATED, refusalStatus(answer.orElse(null), INTERNAL_SERVER_ERROR))
                .data(answer)
                .successPredicate(response -> response.getData() != null && !(response.getData() instanceof FuseError))
                .compose();

    }

    @Override
    public ContentResponse<ValidationResult> validate(Query query) {
        return Builder.<ValidationResult>builder(CREATED, INTERNAL_SERVER_ERROR )
                .data(Optional.of(driver().validateAndRewriteQuery(query)))
                .successPredicate(objectContentResponse -> true)
                .compose();
    }

    @Override
    public ContentResponse<Object> findPath(String ontology, String sourceEntity, String sourceId, String targetEntity,String targetId, String relationType, int maxHops) {
        return Builder.builder(CREATED, INTERNAL_SERVER_ERROR )
                .data(Optional.of(driver().findPath(ontology,sourceEntity,sourceId,targetEntity,targetId,relationType,maxHops)))
                .successPredicate(objectContentResponse -> true)
                .compose();
    }

    @Override
    public ContentResponse<Object> getVertex(String ontology, String type, String id) {
        return Builder.builder(CREATED, INTERNAL_SERVER_ERROR )
                .data(Optional.of(driver().getVertex(ontology,type,id)))
                .successPredicate(objectContentResponse -> true)
                .compose();
    }

    @Override
    public ContentResponse<Object> getNeighbors(String ontology, String type, String id) {
        return Builder.builder(CREATED, INTERNAL_SERVER_ERROR )
                .data(Optional.of(driver().getNeighbors(ontology,type,id)))
                .successPredicate(objectContentResponse -> true)
                .compose();

    }

    @Override
    public ContentResponse<Object> runCypher(String cypher, String ontology) {
        return Builder.builder(CREATED, INTERNAL_SERVER_ERROR )
                .data(driver().runCypher(cypher,ontology))
                .successPredicate(objectContentResponse -> true)
                .compose();

    }

    @Override
    public ContentResponse<Object> runCypher(String cypher, String ontology, int pageSize, String cursorType) {
        return Builder.builder(CREATED, INTERNAL_SERVER_ERROR )
                .data(driver().runCypher(cypher,ontology,pageSize,cursorType))
                .successPredicate(objectContentResponse -> true)
                .compose();
    }

    @Override
    public ContentResponse<Object> run(String query, String type, String ontology, int pageSize, String cursorType) {
        return Builder.builder(CREATED, INTERNAL_SERVER_ERROR )
                .data(driver().run(query, type, ontology, pageSize, cursorType))
                .successPredicate(objectContentResponse -> true)
                .compose();
    }

    @Override
    public ContentResponse<Object> runSparql(String sparql, String ontology, int pageSize, String cursorType) {
        return Builder.builder(CREATED, INTERNAL_SERVER_ERROR )
                .data(driver().runSparql(sparql,ontology,pageSize,cursorType))
                .successPredicate(objectContentResponse -> true)
                .compose();
    }

    @Override
    public ContentResponse<QueryResourceInfo> createAndFetch(CreateQueryRequest request) {
        final ContentResponse<QueryResourceInfo> refused = refusedCursor(request);
        return refused != null ? refused : createAndFetch(this.create(request),request);
    }

    public ContentResponse<QueryResourceInfo> createAndFetch(CreateJsonQueryRequest request) {
        final ContentResponse<QueryResourceInfo> refused = refusedCursor(request);
        return refused != null ? refused : createAndFetch(this.create(request),request);
    }

    /** F25: a cursor request whose fields can't be used is refused (400) before the query is created; null when fine */
    static ContentResponse<QueryResourceInfo> refusedCursor(CreateQueryRequestMetadata request) {
        final FuseError.Refusal refused = StandardCursorController.refusal(request.getCreateCursorRequest());
        if (refused == null) {
            return null;
        }
        return Builder.<QueryResourceInfo>builder(CREATED, BAD_REQUEST)
                .data(Optional.of(new QueryResourceInfo().error(refused)))
                .successPredicate(response -> false)
                .compose();
    }

    private ContentResponse<QueryResourceInfo> createAndFetch(ContentResponse<QueryResourceInfo> queryResourceInfoResponse, CreateQueryRequestMetadata request) {
        if (queryResourceInfoResponse.status() == INTERNAL_SERVER_ERROR || queryResourceInfoResponse.status() == BAD_REQUEST
                || queryResourceInfoResponse.status() == UNPROCESSABLE_ENTITY || queryResourceInfoResponse.status() == CONFLICT) {
            return Builder.<QueryResourceInfo>builder(CREATED, queryResourceInfoResponse.status())
                    .data(Optional.of(queryResourceInfoResponse.getData()))
                    .successPredicate(response -> false)
                    .compose();
        }

        if (request.getCreateCursorRequest() == null) {
            return Builder.<QueryResourceInfo>builder(CREATED, INTERNAL_SERVER_ERROR)
                    .data(Optional.of(queryResourceInfoResponse.getData()))
                    .compose();
        }

        ContentResponse<CursorResourceInfo> cursorResourceInfoResponse =
                this.cursorController.create(queryResourceInfoResponse.getData().getResourceId(), request.getCreateCursorRequest());
        if (cursorResourceInfoResponse.status() != CREATED) {
            return Builder.<QueryResourceInfo>builder(CREATED, INTERNAL_SERVER_ERROR)
                    .data(Optional.of(new QueryResourceInfo(
                            queryResourceInfoResponse.getData().getType(),
                            queryResourceInfoResponse.getData().getResourceUrl(),
                            queryResourceInfoResponse.getData().getResourceId(),
                            queryResourceInfoResponse.getData().getCursorStoreUrl())))
                    .successPredicate(response -> false)
                    .compose();
        }

        if (request.getCreateCursorRequest().getCreatePageRequest() == null) {
            return Builder.<QueryResourceInfo>builder(CREATED, INTERNAL_SERVER_ERROR)
                    .data(Optional.of(new QueryResourceInfo(
                            queryResourceInfoResponse.getData().getType(),
                            queryResourceInfoResponse.getData().getResourceUrl(),
                            queryResourceInfoResponse.getData().getResourceId(),
                            queryResourceInfoResponse.getData().getCursorStoreUrl(),
                            cursorResourceInfoResponse.getData())))
                    .compose();
        }

//      early exist -> in case of parameterized query content already created
        if(queryResourceInfoResponse.getData()!=null &&
                !queryResourceInfoResponse.getData().getCursorResourceInfos().isEmpty() &&
                    !queryResourceInfoResponse.getData().getCursorResourceInfos().get(0).getPageResourceInfos().isEmpty())
            return queryResourceInfoResponse;

        //
        ContentResponse<PageResourceInfo> pageResourceInfoResponse =
                this.pageController.create(
                        queryResourceInfoResponse.getData().getResourceId(),
                        cursorResourceInfoResponse.getData().getResourceId(),
                        request.getCreateCursorRequest().getCreatePageRequest());
        if (pageResourceInfoResponse.status() == INTERNAL_SERVER_ERROR) {
            return Builder.<QueryResourceInfo>builder(CREATED, INTERNAL_SERVER_ERROR)
                    .data(Optional.of(new QueryResourceInfo(
                            queryResourceInfoResponse.getData().getType(),
                            queryResourceInfoResponse.getData().getResourceUrl(),
                            queryResourceInfoResponse.getData().getResourceId(),
                            queryResourceInfoResponse.getData().getCursorStoreUrl(),
                            cursorResourceInfoResponse.getData())))
                    .successPredicate(response -> false)
                    .compose();
        }

        cursorResourceInfoResponse.getData().setPageResourceInfos(Collections.singletonList(pageResourceInfoResponse.getData()));

        ContentResponse<Object> pageDataResponse = this.pageController.getData(
                queryResourceInfoResponse.getData().getResourceId(),
                cursorResourceInfoResponse.getData().getResourceId(),
                pageResourceInfoResponse.getData().getResourceId());

        if (pageDataResponse.status() == INTERNAL_SERVER_ERROR) {
            return Builder.<QueryResourceInfo>builder(CREATED, INTERNAL_SERVER_ERROR)
                    .data(Optional.of(new QueryResourceInfo(
                            queryResourceInfoResponse.getData().getType(),
                            queryResourceInfoResponse.getData().getResourceUrl(),
                            queryResourceInfoResponse.getData().getResourceId(),
                            queryResourceInfoResponse.getData().getCursorStoreUrl(),
                            cursorResourceInfoResponse.getData())))
                    .successPredicate(response -> false)
                    .compose();
        }

        pageResourceInfoResponse.getData().setData(pageDataResponse.getData());
        cursorResourceInfoResponse.getData().setPageResourceInfos(Collections.singletonList(pageResourceInfoResponse.getData()));

        return Builder.<QueryResourceInfo>builder(CREATED, INTERNAL_SERVER_ERROR)
                .data(Optional.of(new QueryResourceInfo(
                        queryResourceInfoResponse.getData().getType(),
                        queryResourceInfoResponse.getData().getResourceUrl(),
                        queryResourceInfoResponse.getData().getResourceId(),
                        queryResourceInfoResponse.getData().getCursorStoreUrl(),
                        cursorResourceInfoResponse.getData())))
                .compose();

    }

    @Override
    public ContentResponse<QueryResourceInfo> callAndFetch(ExecuteStoredQueryRequest request) {
        Optional<QueryResourceInfo> queryResourceInfoResponse = driver().call(request);
        final boolean conflict = queryResourceInfoResponse.isPresent()
                && queryResourceInfoResponse.get().getError() instanceof FuseError.Conflict;
        return Builder.<QueryResourceInfo>builder(conflict ? CONFLICT : CREATED, INTERNAL_SERVER_ERROR)
                .data(queryResourceInfoResponse)
                .compose();
    }

    @Override
    public ContentResponse<Object> fetchNextPage(String queryId, Optional<String> cursorId, int pageSize, boolean deleteCurrentPage) {
        // Q55: an error is not 200: an unknown query 404, an interrupted cursor 409, a refusal 400 (422 for a later page
        // over its traversal budget, as the first page), anything else 500; no answer at all stays 404
        final Optional<Object> page = driver().getNextPageData(queryId, cursorId, pageSize, deleteCurrentPage);
        final Object error = page.map(StandardQueryController::errorOf).orElse(null);
        return Builder.builder(OK, page.isPresent() ? pageFailureStatus(error) : NOT_FOUND)
                .data(page)
                .successPredicate(response -> response.getData() != null && error == null)
                .compose();
    }

    @Override
    public ContentResponse<StoreResourceInfo> getInfo() {
        return Builder.<StoreResourceInfo>builder(OK, NOT_FOUND)
                .data(driver().getInfo())
                .compose();
    }

    @Override
    public ContentResponse<QueryResourceInfo> getInfo(String queryId) {
        return Builder.<QueryResourceInfo>builder(OK, NOT_FOUND)
                .data(driver().getInfo(queryId))
                .compose();
    }

    @Override
    public ContentResponse<Query> getV1(String queryId) {
        return Builder.<Query>builder(OK, NOT_FOUND)
                .data(driver().getV1(queryId))
                .compose();
    }

    @Override
    public ContentResponse<AsgQuery> getAsg(String queryId) {
        return Builder.<AsgQuery>builder(OK, NOT_FOUND)
                .data(driver().getAsg(queryId))
                .compose();
    }

    @Override
    public ContentResponse<PlanNode<Plan>> planVerbose(String queryId) {
        return Builder.<PlanNode<Plan>>builder(OK, NOT_FOUND)
                .data(driver().planVerbose(queryId))
                .compose();
    }

    @Override
    public ContentResponse<PlanWithCost<Plan, PlanDetailedCost>> explain(String queryId) {
        return Builder.<PlanWithCost<Plan, PlanDetailedCost>>builder(OK, NOT_FOUND)
                .data(driver().explain(queryId))
                .compose();
    }

    @Override
    public ContentResponse<Object> profile(String queryId) {
        return Builder.builder(OK, NOT_FOUND)
                .data(driver().profile(queryId))
                .compose();
    }

    @Override
    public ContentResponse<Boolean> delete(String queryId) {
        return Builder.<Boolean>builder(ACCEPTED, NOT_FOUND)
                .data(driver().delete(queryId))
                .compose();
    }

    @Override
    public ContentResponse<PlanWithCost<Plan, PlanDetailedCost>> plan(Query query) {
            return Builder.<PlanWithCost<Plan, PlanDetailedCost>>builder(ACCEPTED, NOT_FOUND)
                .data(driver().plan(query))
                .compose();
    }

    @Override
    public ContentResponse<GraphTraversal> traversal(Query query) {
        return Builder.<GraphTraversal>builder(ACCEPTED, NOT_FOUND)
                .data(driver().traversal(query))
                .compose();
    }
    //endregion

    /**
     * replace execution driver
     * @param driver
     * @return
     */
    public StandardQueryController driver(QueryDriver driver) {
        this.driver = driver;
        return this;
    }

    //region Fields
    private QueryDriver driver;
    private CursorController cursorController;
    private PageController pageController;
    //endregion
}
