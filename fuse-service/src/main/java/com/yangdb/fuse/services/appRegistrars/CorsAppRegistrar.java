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

import com.yangdb.fuse.dispatcher.urlSupplier.AppUrlSupplier;
import com.typesafe.config.Config;
import com.yangdb.fuse.services.auth.AuthSettings;
import org.jooby.Jooby;
import org.jooby.Request;
import org.jooby.Response;

import java.util.Collections;
import java.util.List;

public class CorsAppRegistrar implements AppRegistrar{
    //region AppRegistrar Implementation
    @Override
    public void register(Jooby app, AppUrlSupplier appUrlSupplier) {
        /** CORS: */
        app.use("*", (req, rsp) -> {
            headers(req, rsp);
            if (req.method().equalsIgnoreCase("options")) {
                rsp.end();
            }
        });
        /* Errors too (KNOWN_ISSUES A12): Jooby resets the response before its error handlers run, so a 404 for an unknown
           route or the 500 of an uncaught exception lost the headers above, and a browser page on another origin saw a
           failed request instead of the error. This handler only sets the headers and sends nothing, so the next
           handler (Jooby's default) still renders the error. */
        app.err((req, rsp, err) -> headers(req, rsp));
    }
    //endregion

    static void headers(Request req, Response rsp) {
        String origin = allowedOrigin(req);
        if (origin != null) {
            rsp.header("Access-Control-Allow-Origin", origin);
            if (!"*".equals(origin)) rsp.header("Vary", "Origin");
        }
        rsp.header("Access-Control-Allow-Methods", "POST, GET, OPTIONS, DELETE, PATCH");
        rsp.header("Access-Control-Max-Age", "3600");
        rsp.header("Access-Control-Allow-Headers", "x-requested-with", "origin", "content-type", "accept", "authorization");
    }

    /**
     * {@code fuse.cors.origins} (F1a): the origins a browser page may call from, default {@code ["*"]}. {@code *} is
     * honoured only while {@code fuse.auth.enabled} is false; with authentication on, only listed origins get the
     * header (the request's own origin is echoed), and an engine with the default list answers no other origin.
     */
    static String allowedOrigin(Request req) {
        Config config = req.require(Config.class);
        List<String> origins = config.hasPath(ORIGINS) ? config.getStringList(ORIGINS) : Collections.singletonList("*");
        boolean authOn = config.hasPath(AuthSettings.ENABLED) && config.getBoolean(AuthSettings.ENABLED);
        return allowedOrigin(origins, authOn, req.header("Origin").value(null));
    }

    static String allowedOrigin(List<String> origins, boolean authOn, String origin) {
        if (origins.contains("*") && !authOn) return "*";
        return origin != null && origins.contains(origin) ? origin : null;
    }

    public static final String ORIGINS = "fuse.cors.origins";
}
