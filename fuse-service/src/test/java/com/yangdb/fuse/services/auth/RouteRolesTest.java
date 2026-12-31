package com.yangdb.fuse.services.auth;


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

import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.services.FuseApp;
import com.yangdb.fuse.services.auth.RouteRoles.Access;
import org.jooby.Jooby;
import org.jooby.Route;
import org.junit.Assert;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

public class RouteRolesTest {
    private final RouteRoles roles = new RouteRoles(AuthSettings.DEFAULT_OPEN_PATHS);

    /**
     * Every route FuseApp registers needs a deliberate entry in RouteRoles: a new route fails here until it has one.
     * (Jooby's route list holds the app's own routes and those of the extensions on the test classpath; Metrics'
     * /sys/* routes are added by the module at start and are covered by the /sys rule, see AuthFilterTest.)
     */
    @Test
    public void testEveryRegisteredRouteHasARole() throws Exception {
        List<Route.Definition> routes = Jooby.exportRoutes(new FuseApp(new DefaultAppUrlSupplier("/fuse")));
        Assert.assertTrue("the route list was read", routes.size() > 50);
        List<String> missing = new ArrayList<>();
        for (Route.Definition route : routes) {
            if (route.pattern().equals("/**")) continue; // filters (use("*", ...)): not endpoints
            if (route.pattern().equals("/hello")) continue; // HelloWorldExtension, a test fixture
            if (!roles.classify(route.method(), route.pattern()).isPresent())
                missing.add(route.method() + " " + route.pattern());
        }
        Assert.assertEquals("routes without a role in RouteRoles: " + missing, 0, missing.size());
    }

    /**
     * the routes of the extensions that are not on this module's test classpath
     */
    @Test
    public void testExtensionRoutesHaveRoles() {
        assertAccess(Access.ADMIN, "POST", "/fuse/mapping/register");
        assertAccess(Access.ADMIN, "GET", "/fuse/mapping/plugins");
        assertAccess(Access.ADMIN, "POST", "/fuse/graphql/ontology/:id");
        assertAccess(Access.ADMIN, "POST", "/fuse/dragons/tutorial/load");
        assertAccess(Access.READ, "POST", "/fuse/query/graphQL/run");
        assertAccess(Access.READ, "GET", "/fuse/query/graphQL/run");
        assertAccess(Access.OPEN, "GET", "/dragons/swagger");
        assertAccess(Access.OPEN, "GET", "/dragons/swagger/openapi.json");
    }

    @Test
    public void testOpenPagesHealthAndPreflight() {
        assertAccess(Access.OPEN, "GET", "/");
        assertAccess(Access.OPEN, "GET", "/swagger");
        assertAccess(Access.OPEN, "GET", "/swagger/ui/index.html");
        assertAccess(Access.OPEN, "GET", "/redocly/redocly");
        assertAccess(Access.OPEN, "GET", "/public/assets/swagger/openapi.json");
        assertAccess(Access.OPEN, "GET", "/queryBuilder/cypher");
        assertAccess(Access.OPEN, "GET", "/fuse/health");
        Assert.assertEquals("an open prefix opens reads only", Access.ADMIN, roles.required("POST", "/public/x"));
    }

    @Test
    public void testReadRoutes() {
        assertAccess(Access.READ, "POST", "/fuse/query");
        assertAccess(Access.READ, "GET", "/fuse/query/cypher/run");
        assertAccess(Access.READ, "POST", "/fuse/query/q1/cursor/c1/page");
        assertAccess(Access.READ, "GET", "/fuse/query/q1/projection/aggregate");
        assertAccess(Access.READ, "GET", "/fuse/catalog/ontology/Dragons");
        assertAccess(Access.READ, "GET", "/fuse/dashboard/count");
        assertAccess(Access.READ, "GET", "/fuse/metrics");
        assertAccess(Access.READ, "GET", "/fuse/auth/whoami");
        assertAccess(Access.READ, "GET", "/fuse/version");
    }

    @Test
    public void testVersionNeedsAKeyUnlessOpened() {
        Assert.assertEquals(Access.READ, roles.required("GET", "/fuse/version"));
        Assert.assertEquals(Access.ADMIN, roles.required("POST", "/fuse/version"));
        Assert.assertEquals(Access.OPEN, new RouteRoles(Arrays.asList("/fuse/version")).required("GET", "/fuse/version"));
    }

    @Test
    public void testAdminRoutes() {
        assertAccess(Access.ADMIN, "GET", "/sys/thread-dump");
        assertAccess(Access.ADMIN, "GET", "/sys/metrics");
        assertAccess(Access.ADMIN, "GET", "/fuse/internal/config");
        assertAccess(Access.ADMIN, "GET", "/fuse/catalog/indexProvider/Shifts/materialized/Shift");
        assertAccess(Access.ADMIN, "POST", "/fuse/catalog/indexProvider/Shifts/materialized/Shift/refresh");
        assertAccess(Access.ADMIN, "DELETE", "/fuse/catalog/indexProvider/Shifts/materialized/Shift");
        assertAccess(Access.READ, "GET", "/fuse/catalog/indexProvider/Shifts");
        assertAccess(Access.ADMIN, "GET", "/fuse/load/ontology/Dragons/drop");
        assertAccess(Access.ADMIN, "POST", "/fuse/catalog/ontology");
        assertAccess(Access.ADMIN, "GET", "/fuse/idgen");
        assertAccess(Access.ADMIN, "POST", "/fuse/auth/keys");
        assertAccess(Access.ADMIN, "DELETE", "/fuse/auth/keys/abc");
        assertAccess(Access.ADMIN, "DELETE", "/fuse/projection");
        assertAccess(Access.ADMIN, "DELETE", "/fuse/query/q1/projection");
        // F12 P4: deletes need the admin role; a read key gets 403 (it got 202 before)
        assertAccess(Access.ADMIN, "DELETE", "/fuse/query/q1");
        assertAccess(Access.ADMIN, "DELETE", "/fuse/query/q1/cursor/1");
        assertAccess(Access.ADMIN, "DELETE", "/fuse/query/q1/cursor/1/page/1");
        assertAccess(Access.ADMIN, "POST", "/fuse/sql/ontology/x");
    }

    @Test
    public void testAnUnnamedRouteNeedsAdmin() {
        Assert.assertFalse(roles.classify("GET", "/fuse/something/new").isPresent());
        Assert.assertEquals(Access.ADMIN, roles.required("GET", "/fuse/something/new"));
    }

    @Test
    public void testDotSegmentsNeverReachAnOpenOrReadRule() {
        Assert.assertEquals(Access.ADMIN, roles.required("GET", "/public/../fuse/internal/config"));
        Assert.assertEquals(Access.ADMIN, roles.required("GET", "/fuse/query/../internal/config"));
        Assert.assertEquals(Access.ADMIN, roles.required("GET", "/fuse/health/./"));
        Assert.assertEquals(Access.ADMIN, roles.required("GET", "//fuse/health"));
    }

    @Test
    public void testOpenPathsConfigOpensMetricsAndPrefixes() {
        Assert.assertEquals("metrics are protected by default", Access.READ, roles.required("GET", "/fuse/metrics"));
        RouteRoles opened = new RouteRoles(Arrays.asList("/fuse/health", "/fuse/metrics", "/fuse/dashboard/**"));
        Assert.assertEquals(Access.OPEN, opened.required("GET", "/fuse/metrics"));
        Assert.assertEquals(Access.OPEN, opened.required("GET", "/fuse/dashboard/count"));
        Assert.assertEquals("an open path opens reads only", Access.ADMIN, opened.required("POST", "/fuse/metrics"));
        RouteRoles closed = new RouteRoles(Arrays.asList());
        Assert.assertEquals("health can be closed too", Access.READ, closed.required("GET", "/fuse/health"));
    }

    private void assertAccess(Access expected, String method, String path) {
        Optional<Access> actual = roles.classify(method, path);
        Assert.assertEquals(method + " " + path, Optional.of(expected), actual);
    }
}
