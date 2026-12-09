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

import com.yangdb.fuse.dispatcher.resource.store.ResourceOwner;
import org.jooby.MediaType;
import org.jooby.Request;
import org.jooby.Response;
import org.jooby.Route;
import org.jooby.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * The API authentication filter (F1a), declared first in {@code FuseApp} so it runs before every route, the routes of
 * modules and extensions included. Deny by default: a route {@link RouteRoles} doesn't name needs {@code admin}.
 * <ol>
 *     <li>{@code OPTIONS} passes (a CORS preflight carries no credentials);</li>
 *     <li>open paths pass;</li>
 *     <li>{@code Authorization: Basic ...} or {@code ApiKey ydb_...}; nothing else, or wrong credentials: 401;</li>
 *     <li>a role below the route's: 403;</li>
 *     <li>the principal goes on the request ({@link AuthPrincipal}) and in the logging context ({@code user}).</li>
 * </ol>
 * Until {@link #start} runs, and whenever {@code fuse.auth.enabled} is false, every request passes as before.
 */
public class AuthFilter implements Route.Filter {
    private static final Logger logger = LoggerFactory.getLogger(AuthFilter.class);
    public static final String REALM = "Basic realm=\"yang-db\"";

    private volatile Authenticator authenticator;
    private volatile RouteRoles roles = new RouteRoles(AuthSettings.DEFAULT_OPEN_PATHS);

    public void start(Authenticator authenticator) {
        this.roles = new RouteRoles(authenticator.getSettings().getOpenPaths());
        this.authenticator = authenticator;
        if (authenticator.getSettings().isEnabled()) {
            logger.info("API authentication on: {} user(s) in the config, API keys {}, open paths {}",
                    authenticator.getSettings().getUsers().size(),
                    authenticator.getSettings().isKeysEnabled() ? "on" : "off",
                    authenticator.getSettings().getOpenPaths());
        } else {
            logger.info("API authentication off (fuse.auth.enabled = false): every route is open");
        }
    }

    public Authenticator authenticator() {
        return authenticator;
    }

    public boolean isEnabled() {
        Authenticator current = authenticator;
        return current != null && current.getSettings().isEnabled();
    }

    @Override
    public void handle(Request req, Response rsp, Route.Chain chain) throws Throwable {
        Authenticator current = authenticator;
        if (current == null || !current.getSettings().isEnabled() || req.method().equalsIgnoreCase("OPTIONS")) {
            chain.next(req, rsp);
            return;
        }
        RouteRoles.Access access = roles.required(req.method(), req.path());
        if (access == RouteRoles.Access.OPEN) {
            chain.next(req, rsp);
            return;
        }
        Optional<AuthPrincipal> principal = current.authenticate(req.header("Authorization").value(null), req.ip());
        if (!principal.isPresent()) {
            rsp.header("WWW-Authenticate", REALM);
            deny(rsp, Status.UNAUTHORIZED, "Unauthorized",
                    "credentials required: Authorization: Basic <user:password> or Authorization: ApiKey <key>");
            return;
        }
        Role needed = access == RouteRoles.Access.ADMIN ? Role.ADMIN : Role.READ;
        if (!principal.get().getRole().allows(needed)) {
            logger.warn("forbidden: {} on {} {} needs {}", principal.get(), req.method(), req.path(), needed.label());
            deny(rsp, Status.FORBIDDEN, "Forbidden", "this route needs the '" + needed.label() + "' role");
            return;
        }
        req.set(AuthPrincipal.REQUEST_KEY, principal.get());
        MDC.put(ResourceOwner.MDC_KEY, principal.get().getName());
        chain.next(req, rsp);
    }

    /**
     * the user field of the access log line ({@code RequestLogger}): the principal's name, or {@code -}
     */
    public static String accessLogUser(Request req) {
        return req.<AuthPrincipal>ifGet(AuthPrincipal.REQUEST_KEY).map(AuthPrincipal::getName).orElse("-");
    }

    private static void deny(Response rsp, Status status, String code, String description) throws Throwable {
        //bytes, so no renderer (Jackson would quote a string) touches the body
        String body = "{\"errorCode\":\"" + code + "\",\"errorDescription\":\"" + description.replace("\"", "\\\"") + "\"}";
        rsp.status(status).type(MediaType.json).send(body.getBytes(StandardCharsets.UTF_8));
    }
}
