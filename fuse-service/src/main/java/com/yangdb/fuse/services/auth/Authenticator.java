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

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.yangdb.fuse.executor.resource.ApiKeyRecord;
import com.yangdb.fuse.executor.resource.ApiKeyStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Checks an {@code Authorization} header (F1a): {@code Basic} against the users of the config (PBKDF2), or
 * {@code ApiKey ydb_...} against the key store (SHA-256). Successful password checks and key lookups are remembered
 * for {@code fuse.auth.keys.cacheSeconds}, so a revoked key stops working within that time on every engine task.
 * Failures are logged with the user name or key id and the client address, never the secret.
 */
public class Authenticator {
    private static final Logger logger = LoggerFactory.getLogger(Authenticator.class);

    private final AuthSettings settings;
    private final Supplier<ApiKeyStore> keyStore;
    private final LongSupplier clock;
    private final Cache<String, AuthPrincipal> basicCache;
    private final Cache<String, Optional<ApiKeyRecord>> keyCache;
    private final boolean cached;
    private final Map<String, Long> lastTouched = new ConcurrentHashMap<>();

    public Authenticator(AuthSettings settings, Supplier<ApiKeyStore> keyStore) {
        this(settings, keyStore, System::currentTimeMillis);
    }

    Authenticator(AuthSettings settings, Supplier<ApiKeyStore> keyStore, LongSupplier clock) {
        this.settings = settings;
        this.keyStore = keyStore;
        this.clock = clock;
        int seconds = settings.getCacheSeconds();
        this.cached = seconds > 0;
        this.basicCache = Caffeine.newBuilder().maximumSize(10_000)
                .expireAfterWrite(Math.max(seconds, 1), TimeUnit.SECONDS).build();
        this.keyCache = Caffeine.newBuilder().maximumSize(10_000)
                .expireAfterWrite(Math.max(seconds, 1), TimeUnit.SECONDS).build();
    }

    public AuthSettings getSettings() {
        return settings;
    }

    public ApiKeyStore keyStore() {
        return keyStore.get();
    }

    /**
     * the principal the header proves, or empty (missing, malformed or wrong credentials)
     *
     * @param client the caller's address, for the failure log line
     */
    public Optional<AuthPrincipal> authenticate(String authorization, String client) {
        if (authorization == null) return Optional.empty();
        String value = authorization.trim();
        int space = value.indexOf(' ');
        if (space < 0) return Optional.empty();
        String scheme = value.substring(0, space);
        String credentials = value.substring(space + 1).trim();
        if (scheme.equalsIgnoreCase("Basic")) return basic(value, credentials, client);
        if (scheme.equalsIgnoreCase("ApiKey") && settings.isKeysEnabled()) return apiKey(credentials, client);
        return Optional.empty();
    }

    private Optional<AuthPrincipal> basic(String header, String credentials, String client) {
        String cacheKey = ApiKeys.sha256Hex(header);
        AuthPrincipal known = cached ? basicCache.getIfPresent(cacheKey) : null;
        if (known != null) return Optional.of(known);
        String decoded;
        try {
            decoded = new String(Base64.getDecoder().decode(credentials), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            logger.warn("authentication failed: malformed basic credentials from {}", client);
            return Optional.empty();
        }
        int colon = decoded.indexOf(':');
        if (colon < 0) {
            logger.warn("authentication failed: malformed basic credentials from {}", client);
            return Optional.empty();
        }
        String name = decoded.substring(0, colon);
        AuthSettings.User user = settings.getUsers().get(name);
        if (user == null || !PasswordHash.verify(decoded.substring(colon + 1), user.passwordHash)) {
            logger.warn("authentication failed: user '{}' from {}", name, client);
            return Optional.empty();
        }
        AuthPrincipal principal = new AuthPrincipal(user.name, user.role, AuthPrincipal.BASIC, null);
        if (cached) basicCache.put(cacheKey, principal);
        return Optional.of(principal);
    }

    private Optional<AuthPrincipal> apiKey(String credentials, String client) {
        Optional<ApiKeys.Key> key = ApiKeys.parse(credentials);
        if (!key.isPresent()) {
            logger.warn("authentication failed: malformed API key from {}", client);
            return Optional.empty();
        }
        String id = key.get().id;
        Optional<ApiKeyRecord> record = cached ?
                keyCache.get(id, k -> keyStore.get().get(k)) : keyStore.get().get(id);
        long now = clock.getAsLong();
        if (!record.isPresent() || !record.get().isActive(now) || !ApiKeys.matches(key.get().secret, record.get().getSecretHash())) {
            logger.warn("authentication failed: API key '{}' ({}) from {}", id,
                    !record.isPresent() ? "unknown" : !record.get().isActive(now) ? "revoked or expired" : "wrong secret", client);
            return Optional.empty();
        }
        touch(id, now);
        return Optional.of(new AuthPrincipal(record.get().getName(), Role.of(record.get().getRole()), AuthPrincipal.API_KEY, id));
    }

    /**
     * writes {@code lastUsed} at most once per cache period per key, so a busy key doesn't write on every request
     */
    private void touch(String id, long now) {
        long period = Math.max(settings.getCacheSeconds(), 1) * 1000L;
        Long last = lastTouched.get(id);
        if (last != null && now - last < period) return;
        lastTouched.put(id, now);
        try {
            keyStore.get().touch(id, now);
        } catch (RuntimeException e) {
            logger.debug("lastUsed of API key '{}' not written: {}", id, e.toString());
        }
    }

    /**
     * forgets a key here at once (a revocation reaches the other engine tasks within the cache period)
     */
    public void invalidate(String id) {
        keyCache.invalidate(id);
    }
}
