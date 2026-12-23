package com.yangdb.fuse.services.appRegistrars;

/*-
 * #%L
 * fuse-core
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


import com.codahale.metrics.MetricRegistry;
import com.yangdb.fuse.dispatcher.metrics.FuseMetrics;
import com.yangdb.fuse.dispatcher.urlSupplier.AppUrlSupplier;
import org.jooby.Jooby;
import org.jooby.MediaType;
import org.jooby.Route;
import org.jooby.metrics.Metrics;

/**
 * F15: {@code GET /fuse/metrics} (Prometheus text format) and the per-language query timer. The timer is a route
 * filter ({@code complete}), so the query controllers and the executor are untouched.
 */
public class MetricsAppRegistrar implements AppRegistrar {
    public static final String METRICS_PATH = "/fuse/metrics";
    /** the fixed cypher, sparql and v1 query routes: post (create) and run */
    private static final java.util.regex.Pattern FIXED_LANGUAGE_ROUTE =
            java.util.regex.Pattern.compile(".*/query/(cypher|sparql|v1)(?:/run)?");
    /** jooby-metrics' counter of the requests its request timer has started and not finished */
    static final String REQUESTS_ACTIVE = "request.actives";
    static final String START_ATTRIBUTE = "fuse.metrics.start";

    @Override
    public void register(Jooby app, AppUrlSupplier appUrlSupplier) {
        app.before((req, rsp) -> req.set(START_ATTRIBUTE, System.nanoTime()));
        app.complete((req, rsp, cause) -> {
            String language = language(req.route().pattern(), req.param(QueryLanguageRoutesRegistrar.LANG_KEY).value(null));
            Long start = req.<Long>ifGet(START_ATTRIBUTE).orElse(null);
            if (language != null && start != null) {
                FuseMetrics.recordQuery(language, System.nanoTime() - start);
            }
        });
        app.get(METRICS_PATH, (req, rsp) -> rsp.type(MediaType.valueOf("text/plain; version=0.0.4; charset=utf-8"))
                .send(FuseMetrics.registry().scrape()));
    }

    /**
     * the jooby-metrics module with its request timer on every method ({@code request()} times GET only); the timer's
     * {@code request.actives} counter is the {@code fuse_requests_in_flight} gauge
     */
    public static Metrics timeRequests(MetricRegistry registry) {
        FuseMetrics.bindRequestsInFlight(registry.counter(REQUESTS_ACTIVE)::getCount);
        return new Metrics(registry).request("*", "*");
    }

    /** the language of a /:lang route or a fixed cypher/sparql/v1 route (query post and run), null for every other route */
    static String language(String pattern, String lang) {
        if (pattern != null) {
            // Q58: the fixed routes of QueryControllerRegistrar serve before the generic /:lang ones
            java.util.regex.Matcher fixed = FIXED_LANGUAGE_ROUTE.matcher(pattern);
            if (fixed.matches()) {
                return fixed.group(1);
            }
        }
        if (pattern == null || !pattern.contains("/:" + QueryLanguageRoutesRegistrar.LANG_KEY)) {
            return null;
        }
        // the language is client input and becomes a tag value: keep the number of distinct tags bounded
        return lang != null && lang.matches("[A-Za-z0-9_-]{1,24}") ? lang : "unknown";
    }
}
