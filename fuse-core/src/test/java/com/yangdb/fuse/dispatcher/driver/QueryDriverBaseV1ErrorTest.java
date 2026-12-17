package com.yangdb.fuse.dispatcher.driver;

/*-
 * #%L
 * fuse-core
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

import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.InMemoryResourceStore;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.resourceInfo.QueryResourceInfo;
import com.yangdb.fuse.model.transport.CreateJsonQueryRequest;
import com.yangdb.fuse.model.transport.CreateQueryRequest;
import com.yangdb.fuse.model.validation.ValidationResult;
import org.junit.Before;
import org.junit.Test;

import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * F12 P4: a V1 query whose translation fails with a {@link FuseError} keeps that error, so an entity or relationship
 * type the ontology doesn't have (a {@link FuseError.Refusal}) is 400 as in Cypher; before, every failure became a
 * plain {@link FuseError} (500). Any other failure still is.
 */
public class QueryDriverBaseV1ErrorTest {
    private RuntimeException translateFailure;
    private QueryDriverBase driver;

    @Before
    public void setUp() {
        driver = new QueryDriverBase(null, null, null, null, query -> ValidationResult.OK, new InMemoryResourceStore(),
                new DefaultAppUrlSupplier("/fuse")) {
            @Override
            protected Optional<QueryResourceInfo> create(CreateJsonQueryRequest request, QueryMetadata metadata) {
                return Optional.empty();
            }

            @Override
            protected AsgQuery transform(Query query) {
                throw translateFailure;
            }

            @Override
            protected QueryResource createResource(CreateQueryRequest request, Query query, AsgQuery asgQuery, QueryMetadata metadata) {
                return new QueryResource(request, query, asgQuery, metadata, null);
            }

            @Override
            protected PlanWithCost<Plan, PlanDetailedCost> planWithCost(QueryMetadata metadata, AsgQuery query) {
                return null;
            }

            @Override
            protected AsgQuery rewrite(AsgQuery asgQuery) {
                return asgQuery;
            }
        };
    }

    private FuseError createError() {
        Query query = Query.Builder.instance().withName("q").withOnt("Dragons").build();
        return driver.create(new CreateQueryRequest("q", "q", query)).get().getError();
    }

    @Test
    public void testUnknownEntityTypeInAV1QueryIsARefusal() {
        translateFailure = new FuseError.FuseErrorException(
                new FuseError.Refusal("No Ontology entity for value ", "No Ontology entity for value[Wyvern]"));
        FuseError error = createError();
        assertTrue("400: " + error, error instanceof FuseError.Refusal);
        assertEquals("No Ontology entity for value[Wyvern]", error.getErrorDescription());
    }

    @Test
    public void testOtherTranslationFailureStaysAPlainError() {
        translateFailure = new IllegalStateException("boom");
        FuseError error = createError();
        assertFalse("500: " + error, error instanceof FuseError.Refusal);
        assertEquals("Query", error.getErrorCode());
        assertEquals("boom", error.getErrorDescription());
    }
}
