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

import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.DefaultServerTransportSecurityValidator;
import io.modelcontextprotocol.server.transport.HttpServletStreamableServerTransportProvider;
import jakarta.servlet.DispatcherType;
import org.eclipse.jetty.ee11.servlet.FilterHolder;
import org.eclipse.jetty.ee11.servlet.ServletContextHandler;
import org.eclipse.jetty.ee11.servlet.ServletHolder;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The streamable HTTP transport of MCP revision 2025-11-25: the SDK's servlet transport (POST, the GET stream, DELETE,
 * {@code Mcp-Session-Id}) in an embedded Jetty, behind {@link McpHttpGate}. The tools are the stdio server's.
 */
public final class McpHttpServer implements AutoCloseable {
    public static final String ENDPOINT = "/mcp";
    /** a JSON-RPC message larger than this is refused with 413 (tool arguments are a few KB) */
    static final int MAX_REQUEST_BYTES = 1024 * 1024;

    /** {@code engine}: the engine checks the caller's Authorization header; {@code none}: no check (localhost only) */
    public enum Auth { ENGINE, NONE }

    /** the {@code YANGDB_MCP_HTTP_*} settings */
    public record Settings(String host, int port, Auth auth, List<String> allowedOrigins, List<String> allowedHosts) {
        public static final String DEFAULT_HOST = "127.0.0.1";
        public static final int DEFAULT_PORT = 8899;
        static final List<String> LOOPBACK_HOSTS = List.of("localhost:*", "127.0.0.1:*", "[::1]:*");

        public Settings {
            if (auth == Auth.NONE && !loopback(host)) {
                throw new IllegalArgumentException("YANGDB_MCP_HTTP_AUTH=none is allowed on a loopback host only, not " + host);
            }
        }

        public static Settings fromEnvironment(Map<String, String> env) {
            String host = value(env, "YANGDB_MCP_HTTP_HOST", DEFAULT_HOST);
            int port = Integer.parseInt(value(env, "YANGDB_MCP_HTTP_PORT", String.valueOf(DEFAULT_PORT)));
            String auth = value(env, "YANGDB_MCP_HTTP_AUTH", "engine");
            if (!auth.equals("engine") && !auth.equals("none")) {
                throw new IllegalArgumentException("YANGDB_MCP_HTTP_AUTH is engine or none, not " + auth);
            }
            List<String> hosts = list(env.get("YANGDB_MCP_HTTP_ALLOWED_HOSTS"));
            if (hosts.isEmpty() && !loopback(host)) {
                // the loopback default would refuse every remote request with 421: say so at startup instead
                throw new IllegalArgumentException("YANGDB_MCP_HTTP_ALLOWED_HOSTS is required on a non-loopback host (" + host + ")");
            }
            return new Settings(host, port, auth.equals("none") ? Auth.NONE : Auth.ENGINE,
                    list(env.get("YANGDB_MCP_HTTP_ALLOWED_ORIGINS")), hosts.isEmpty() ? LOOPBACK_HOSTS : hosts);
        }

        private static boolean loopback(String host) {
            try {
                return InetAddress.getByName(host).isLoopbackAddress();
            } catch (UnknownHostException e) {
                return false;
            }
        }

        private static String value(Map<String, String> env, String name, String fallback) {
            String value = env.get(name);
            return value == null || value.isBlank() ? fallback : value.trim();
        }

        private static List<String> list(String commaSeparated) {
            return commaSeparated == null ? List.of() : Arrays.stream(commaSeparated.split(","))
                    .map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toList());
        }
    }

    private final Server jetty;
    private final McpSyncServer mcp;

    private McpHttpServer(Server jetty, McpSyncServer mcp) {
        this.jetty = jetty;
        this.mcp = mcp;
    }

    /**
     * Starts the server.
     *
     * @param engine    checks credentials ({@link HttpYangDbApi#whoami}; give it a short timeout, a request waits on it);
     *                  unused with {@link Auth#NONE}
     * @param configure adds the tools and resources to the SDK's builder and builds the server
     *                  ({@link YangDbMcpServer#configure})
     */
    public static McpHttpServer start(Settings settings, HttpYangDbApi engine, McpJsonMapper json,
                                      Function<McpServer.SyncSpecification<?>, McpSyncServer> configure) throws Exception {
        HttpServletStreamableServerTransportProvider transport = HttpServletStreamableServerTransportProvider.builder()
                .jsonMapper(json)
                .mcpEndpoint(ENDPOINT)
                .maxRequestSize(MAX_REQUEST_BYTES)
                .build(); // the SDK's default sweep closes a session idle for 30 to 60 minutes
        McpSyncServer mcp = configure.apply(McpServer.sync(transport));
        McpHttpGate gate = new McpHttpGate(DefaultServerTransportSecurityValidator.builder()
                .allowedOrigins(settings.allowedOrigins()).allowedHosts(settings.allowedHosts()).build(),
                transport.protocolVersions(), settings.auth() == Auth.ENGINE ? engine : null);

        ServletContextHandler context = new ServletContextHandler();
        ServletHolder servlet = new ServletHolder(transport);
        servlet.setAsyncSupported(true);
        context.addServlet(servlet, ENDPOINT);
        FilterHolder filter = new FilterHolder(gate);
        filter.setAsyncSupported(true);
        context.addFilter(filter, "/*", EnumSet.of(DispatcherType.REQUEST));

        Server jetty = new Server();
        ServerConnector connector = new ServerConnector(jetty);
        connector.setHost(settings.host());
        connector.setPort(settings.port());
        jetty.addConnector(connector);
        jetty.setHandler(context);
        jetty.setStopAtShutdown(true);
        jetty.start();
        return new McpHttpServer(jetty, mcp);
    }

    /** the port it listens on (the one chosen when the settings ask for port 0) */
    public int port() {
        return ((ServerConnector) jetty.getConnectors()[0]).getLocalPort();
    }

    @Override
    public void close() throws Exception {
        mcp.close();
        jetty.stop();
    }
}
