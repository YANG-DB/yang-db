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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.dispatcher.urlSupplier.AppUrlSupplier;
import com.yangdb.fuse.executor.resource.ApiKeyRecord;
import com.yangdb.fuse.services.auth.ApiKeys;
import com.yangdb.fuse.services.auth.AuthFilter;
import com.yangdb.fuse.services.auth.AuthPrincipal;
import com.yangdb.fuse.services.auth.Authenticator;
import com.yangdb.fuse.services.auth.Role;
import org.jooby.Jooby;
import org.jooby.MediaType;
import org.jooby.Request;
import org.jooby.Result;
import org.jooby.Results;
import org.jooby.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * API keys and the caller's identity (F1a):
 * <ul>
 *     <li>{@code POST /fuse/auth/keys} {@code {"name": "...", "role": "read", "expires": "2027-06-30"}}: a new key,
 *     shown once;</li>
 *     <li>{@code GET /fuse/auth/keys}: every key, without hashes;</li>
 *     <li>{@code DELETE /fuse/auth/keys/:id}: revokes (the document stays, for audit);</li>
 *     <li>{@code GET /fuse/auth/whoami}: the caller's name and role.</li>
 * </ul>
 * The key routes need {@code admin} (see {@code RouteRoles}). Rotation: create a new key, move the client, revoke the
 * old one; or give the old key an {@code expires} for an overlap. There is no in-place regeneration.
 */
public class AuthAppRegistrar implements AppRegistrar {
    private static final Logger logger = LoggerFactory.getLogger(AuthAppRegistrar.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final AuthFilter filter;

    public AuthAppRegistrar(AuthFilter filter) {
        this.filter = filter;
    }

    @Override
    public void register(Jooby app, AppUrlSupplier appUrlSupplier) {
        app.get("/fuse/auth/whoami", req -> {
            Optional<AuthPrincipal> principal = req.<AuthPrincipal>ifGet(AuthPrincipal.REQUEST_KEY);
            Map<String, Object> out = principal.map(AuthPrincipal::describe).orElseGet(() -> {
                Map<String, Object> anonymous = new LinkedHashMap<>();
                anonymous.put("name", "anonymous");
                anonymous.put("authenticated", false);
                return anonymous;
            });
            return json(out, Status.OK);
        });

        app.post("/fuse/auth/keys", req -> {
            Authenticator authenticator = filter.authenticator();
            if (authenticator == null || !authenticator.getSettings().isKeysEnabled())
                return error(Status.NOT_FOUND, "API keys are off (fuse.auth.keys.enabled = false)");
            JsonNode body;
            try {
                body = MAPPER.readTree(req.body().value("{}"));
            } catch (Exception e) {
                return error(Status.BAD_REQUEST, "the body must be JSON: {\"name\": ..., \"role\": ..., \"expires\": ...}");
            }
            String name = body.path("name").asText("").trim();
            if (name.isEmpty()) return error(Status.BAD_REQUEST, "a key needs a name");
            Role role;
            try {
                role = Role.of(body.path("role").asText("read"));
            } catch (IllegalArgumentException e) {
                return error(Status.BAD_REQUEST, e.getMessage());
            }
            Long expires = null;
            if (body.hasNonNull("expires")) {
                try {
                    expires = parseExpiry(body.get("expires").asText());
                } catch (DateTimeParseException e) {
                    return error(Status.BAD_REQUEST, "expires must be a date (2027-06-30) or an instant (2027-06-30T12:00:00Z)");
                }
            }
            String createdBy = req.<AuthPrincipal>ifGet(AuthPrincipal.REQUEST_KEY).map(AuthPrincipal::getName).orElse("anonymous");
            ApiKeys.Key key = ApiKeys.generate();
            ApiKeyRecord record = new ApiKeyRecord(key.id, name, role.label(), ApiKeys.sha256Hex(key.secret),
                    System.currentTimeMillis(), createdBy, expires, null, null);
            if (!authenticator.keyStore().create(record))
                return error(Status.CONFLICT, "key id collision, try again");
            logger.info("API key '{}' ({}, role {}) created by {}", key.id, name, role.label(), createdBy);
            Map<String, Object> out = record.describe();
            out.put("key", key.value());
            return json(out, Status.CREATED);
        });

        app.get("/fuse/auth/keys", req -> {
            Authenticator authenticator = filter.authenticator();
            if (authenticator == null || !authenticator.getSettings().isKeysEnabled())
                return error(Status.NOT_FOUND, "API keys are off (fuse.auth.keys.enabled = false)");
            List<Map<String, Object>> keys = authenticator.keyStore().list().stream()
                    .map(ApiKeyRecord::describe).collect(Collectors.toList());
            return json(keys, Status.OK);
        });

        app.delete("/fuse/auth/keys/:id", req -> {
            Authenticator authenticator = filter.authenticator();
            if (authenticator == null || !authenticator.getSettings().isKeysEnabled())
                return error(Status.NOT_FOUND, "API keys are off (fuse.auth.keys.enabled = false)");
            String id = req.param("id").value();
            if (!authenticator.keyStore().revoke(id, System.currentTimeMillis()))
                return error(Status.NOT_FOUND, "no API key '" + id + "'");
            authenticator.invalidate(id);
            logger.info("API key '{}' revoked by {}", id, by(req));
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("id", id);
            out.put("revoked", true);
            return json(out, Status.OK);
        });
    }

    /**
     * a date means the key works through that day (UTC); an instant is taken as is
     */
    static long parseExpiry(String value) {
        if (value.length() == 10) {
            return LocalDate.parse(value).plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
        }
        return Instant.parse(value).toEpochMilli();
    }

    private static String by(Request req) {
        return req.<AuthPrincipal>ifGet(AuthPrincipal.REQUEST_KEY).map(AuthPrincipal::getName).orElse("anonymous");
    }

    private static Result json(Object body, Status status) {
        return Results.with(body, status).type(MediaType.json);
    }

    private static Result error(Status status, String description) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("errorCode", status.reason());
        out.put("errorDescription", description);
        return json(out, status);
    }
}
