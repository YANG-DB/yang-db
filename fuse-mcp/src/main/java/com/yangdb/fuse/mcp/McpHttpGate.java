package com.yangdb.fuse.mcp;

/*-
 * #%L
 * fuse-mcp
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
import io.modelcontextprotocol.server.transport.ServerTransportSecurityException;
import io.modelcontextprotocol.server.transport.ServerTransportSecurityValidator;
import io.modelcontextprotocol.spec.HttpHeaders;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the streamable HTTP transport checks before the SDK's servlet sees a request, in this order (the cheap checks
 * first, so a refused request never reaches the engine):
 * <ol>
 *     <li>Origin and Host (DNS rebinding): the SDK's validator; a bad Origin is 403, a bad Host 421;</li>
 *     <li>{@code MCP-Protocol-Version} on a request inside a session: one the server does not speak is 400;</li>
 *     <li>the credential, unless authentication is off: the request's {@code Authorization} header is sent to the
 *     engine's {@code GET /fuse/auth/whoami}; missing, refused, or an engine with authentication off is 401.</li>
 * </ol>
 * The SDK transport answers its own refusals (no session id, unknown session, malformed JSON) with its {@code McpError}
 * serialized as it is, stack trace included (Q74): {@link #doFilter} rewrites such an error body to a plain JSON-RPC error.
 */
class McpHttpGate extends HttpFilter {
    private static final Logger LOG = LoggerFactory.getLogger(McpHttpGate.class);
    private final ServerTransportSecurityValidator originAndHost;
    private final List<String> protocolVersions;
    /** null: authentication off ({@code YANGDB_MCP_HTTP_AUTH=none}) */
    private final HttpYangDbApi engine;
    private final ObjectMapper mapper = new ObjectMapper();

    McpHttpGate(ServerTransportSecurityValidator originAndHost, List<String> protocolVersions, HttpYangDbApi engine) {
        this.originAndHost = originAndHost;
        this.protocolVersions = protocolVersions;
        this.engine = engine;
    }

    @Override
    protected void doFilter(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws IOException, ServletException {
        try {
            originAndHost.validateHeaders(headers(request));
        } catch (ServerTransportSecurityException e) {
            refuse(response, e.getStatusCode(), e.getMessage());
            return;
        }
        // 2025-11-25 sends the header on the requests after initialization, so only a request inside a session has it
        String version = request.getHeader(HttpHeaders.PROTOCOL_VERSION);
        if (version != null && request.getHeader(HttpHeaders.MCP_SESSION_ID) != null && !protocolVersions.contains(version)) {
            refuse(response, HttpServletResponse.SC_BAD_REQUEST, "Unsupported MCP-Protocol-Version " + version + "; supported: " + protocolVersions);
            return;
        }
        if (engine != null) {
            String refusal;
            try {
                refusal = credentialRefusal(request.getHeader("Authorization"));
            } catch (IOException e) {
                refuse(response, HttpServletResponse.SC_BAD_GATEWAY, "The engine could not check the credential: " + e.getMessage());
                return;
            }
            if (refusal != null) {
                response.setHeader("WWW-Authenticate", "ApiKey realm=\"yang-db\", Basic realm=\"yang-db\"");
                refuse(response, HttpServletResponse.SC_UNAUTHORIZED, refusal);
                return;
            }
        }
        ErrorBodyFilter filtered = new ErrorBodyFilter(response);
        chain.doFilter(request, filtered);
        filtered.finish();
    }

    /**
     * Holds back the body of an error response (status 400 and up; the SDK sets the status before it writes) and, when
     * it is a serialized {@code McpError} (it has {@code jsonRpcError}), answers a JSON-RPC error with its code and
     * message only; the rest goes to the log. Any other body, and every non-error response (the SSE streams), passes
     * through untouched.
     */
    private final class ErrorBodyFilter extends HttpServletResponseWrapper {
        private StringWriter held;
        private PrintWriter writer;

        ErrorBodyFilter(HttpServletResponse response) {
            super(response);
        }

        @Override
        public PrintWriter getWriter() throws IOException {
            if (getStatus() < HttpServletResponse.SC_BAD_REQUEST) {
                return super.getWriter();
            }
            if (writer == null) {
                held = new StringWriter();
                writer = new PrintWriter(held);
            }
            return writer;
        }

        void finish() throws IOException {
            if (held == null) {
                return;
            }
            writer.flush();
            String body = held.toString();
            JsonNode error;
            try {
                error = mapper.readTree(body).path("jsonRpcError");
            } catch (IOException e) {
                error = null;
            }
            if (error == null || !error.isObject()) {
                super.getWriter().write(body);
                return;
            }
            LOG.info("MCP transport refused a request with {}: {}", getStatus(), error);
            int code = error.path("code").asInt(-32600);
            // -32601 (method not found) is what the SDK reuses for a missing session id; no HTTP error is an unknown method
            refuse((HttpServletResponse) getResponse(), getStatus(), code == -32601 ? -32600 : code,
                    error.path("message").asText("Invalid request"));
        }
    }

    /** why the engine does not accept this Authorization value, or null when it does; IOException: no answer */
    private String credentialRefusal(String authorization) throws IOException {
        if (authorization == null || authorization.isBlank()) {
            return "Authorization required: send the engine's credential (Authorization: ApiKey ydb_... or Basic)";
        }
        try {
            JsonNode who = mapper.readTree(engine.whoami(authorization));
            // with authentication on, whoami names a role; with it off it answers {"name":"anonymous","authenticated":false}
            if (who.path("role").asText("").isEmpty()) {
                return "The engine has authentication off, so it cannot check a credential: turn it on (fuse.auth.enabled) "
                        + "or run this server with YANGDB_MCP_HTTP_AUTH=none on localhost only";
            }
            return null;
        } catch (YangDbApiException e) {
            if (e.getStatus() != HttpServletResponse.SC_UNAUTHORIZED && e.getStatus() != HttpServletResponse.SC_FORBIDDEN) {
                throw e;
            }
            return "The engine refused the credential (" + e.getStatus() + ")";
        }
    }

    private static Map<String, List<String>> headers(HttpServletRequest request) {
        Map<String, List<String>> headers = new LinkedHashMap<>();
        for (String name : Collections.list(request.getHeaderNames())) {
            headers.put(name, Collections.list(request.getHeaders(name)));
        }
        return headers;
    }

    /** an HTTP error whose body is a JSON-RPC error response without an id; the id is null, as JSON-RPC 2.0 requires when it is unknown */
    private void refuse(HttpServletResponse response, int status, String message) throws IOException {
        refuse(response, status, -32600, message);
    }

    private void refuse(HttpServletResponse response, int status, int code, String message) throws IOException {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", code);
        error.put("message", message);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jsonrpc", "2.0");
        body.put("id", null);
        body.put("error", error);
        response.resetBuffer();
        response.setStatus(status);
        response.setContentType("application/json");
        response.getOutputStream().write(mapper.writeValueAsString(body).getBytes(StandardCharsets.UTF_8));
    }
}
