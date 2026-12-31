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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Which role each route needs (F1a): the one table, read first rule first. {@link #classify} is empty for a route
 * no rule names; {@link AuthFilter} then asks for {@code admin} (deny by default), and {@code RouteRolesTest} fails, so
 * a new route needs a deliberate entry here.
 * <p>
 * Paths are matched as Jooby sees them; a path with a {@code .} or {@code ..} segment or an empty segment is never
 * open nor {@code read}, so it can't reach a protected route through an open prefix.
 */
public final class RouteRoles {
    public enum Access { OPEN, READ, ADMIN }

    private static final Set<String> ANY = Collections.emptySet();
    private static final Set<String> READS = set("GET", "HEAD");
    private static final Set<String> WRITES = set("POST", "PUT", "DELETE", "PATCH");

    private static final class Rule {
        final Set<String> methods;
        final Pattern path;
        final Access access;

        Rule(Set<String> methods, String regex, Access access) {
            this.methods = methods;
            this.path = Pattern.compile(regex);
            this.access = access;
        }

        boolean matches(String method, String path) {
            return (methods.isEmpty() || methods.contains(method)) && this.path.matcher(path).matches();
        }
    }

    private static final List<Rule> RULES = Arrays.asList(
            // static pages and the API description: no data
            new Rule(READS, "/", Access.OPEN),
            new Rule(READS, "/swagger(/.*)?", Access.OPEN),
            new Rule(READS, "/redocly(/.*)?", Access.OPEN),
            new Rule(READS, "/dragons/swagger(/.*)?", Access.OPEN),
            new Rule(READS, "/public/.*", Access.OPEN),
            new Rule(READS, "/assets/.*", Access.OPEN),
            new Rule(READS, "/queryBuilder/.*", Access.OPEN),
            new Rule(READS, "/bigdesk", Access.OPEN),
            // admin: internals, loading, registration, key management
            new Rule(ANY, "/sys(/.*)?", Access.ADMIN),
            new Rule(ANY, "/fuse/internal(/.*)?", Access.ADMIN),
            new Rule(ANY, "/fuse/load(/.*)?", Access.ADMIN),
            new Rule(ANY, "/fuse/dragons/.*", Access.ADMIN),
            new Rule(ANY, "/fuse/idgen(/.*)?", Access.ADMIN),
            new Rule(ANY, "/fuse/auth/keys(/.*)?", Access.ADMIN),
            new Rule(ANY, "/fuse/mapping(/.*)?", Access.ADMIN),
            new Rule(ANY, "/fuse/(sql|sparql|graphql)/ontology(/.*)?", Access.ADMIN),
            new Rule(WRITES, "/fuse/catalog(/.*)?", Access.ADMIN),
            // F51.3: its answer can hold the error OpenSearch gave (a query's profile has the status without it)
            new Rule(READS, "/fuse/catalog/indexProvider/[^/]+/materialized/[^/]+", Access.ADMIN),
            new Rule(set("DELETE"), "/fuse/projection", Access.ADMIN),
            new Rule(set("DELETE"), "/fuse/query/[^/]+/projection", Access.ADMIN),
            // F12 P4: deleting a query, a cursor or a page changes what other callers see: not for a read key
            new Rule(set("DELETE"), "/fuse/query(/.*)?", Access.ADMIN),
            // read: queries, cursors, pages, projections, the catalog, the dashboard, metrics
            new Rule(ANY, "/fuse/query(/.*)?", Access.READ),
            new Rule(READS, "/fuse/catalog(/.*)?", Access.READ),
            new Rule(READS, "/fuse/dashboard(/.*)?", Access.READ),
            new Rule(READS, "/fuse/projection", Access.READ),
            new Rule(READS, "/fuse/metrics", Access.READ),
            new Rule(READS, "/fuse/health", Access.READ),
            new Rule(READS, "/fuse/version", Access.READ),
            new Rule(READS, "/fuse/auth/whoami", Access.READ),
            new Rule(READS, "/fuse/?", Access.READ)
    );

    private final List<String> openPaths;

    /**
     * @param openPaths {@code fuse.auth.openPaths}: exact paths, or a prefix ending in {@code /**}
     */
    public RouteRoles(List<String> openPaths) {
        this.openPaths = new ArrayList<>(openPaths);
    }

    /**
     * the access a request needs; empty when no rule names the route
     */
    public Optional<Access> classify(String method, String path) {
        String m = method.toUpperCase(Locale.ROOT);
        if (!isPlain(path)) return Optional.empty();
        if (READS.contains(m) && isOpenPath(path)) return Optional.of(Access.OPEN);
        for (Rule rule : RULES) {
            if (rule.matches(m, path)) return Optional.of(rule.access);
        }
        return Optional.empty();
    }

    /**
     * the access a request needs: {@code admin} for a route no rule names
     */
    public Access required(String method, String path) {
        return classify(method, path).orElse(Access.ADMIN);
    }

    private boolean isOpenPath(String path) {
        for (String open : openPaths) {
            if (open.endsWith("/**")) {
                String prefix = open.substring(0, open.length() - 2);
                if (path.startsWith(prefix) || path.equals(prefix.substring(0, prefix.length() - 1))) return true;
            } else if (open.equals(path)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isPlain(String path) {
        if (path == null || !path.startsWith("/")) return false;
        if (path.contains("//") || path.contains("\\")) return false;
        for (String segment : path.split("/")) {
            if (segment.equals(".") || segment.equals("..")) return false;
        }
        return true;
    }

    private static Set<String> set(String... methods) {
        return Collections.unmodifiableSet(new HashSet<>(Arrays.asList(methods)));
    }
}
