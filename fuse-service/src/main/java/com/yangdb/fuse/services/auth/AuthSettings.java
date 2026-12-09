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

import com.typesafe.config.Config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The {@code fuse.auth.*} keys (F1a). Authentication is off by default: an engine without these keys behaves as before.
 * <pre>
 * fuse.auth.enabled = false
 * fuse.auth.users = [ { name = "admin", role = "admin", passwordHash = ${?YANGDB_ADMIN_PASSWORD_HASH} } ]
 * fuse.auth.openPaths = [ "/fuse/health" ]     # add "/fuse/metrics" to let a scraper in without credentials
 * fuse.auth.keys.enabled = true                # API keys in fuse_system
 * fuse.auth.keys.cacheSeconds = 60             # how long a key lookup or a password check is remembered
 * </pre>
 */
public final class AuthSettings {
    public static final String ENABLED = "fuse.auth.enabled";
    public static final String USERS = "fuse.auth.users";
    public static final String OPEN_PATHS = "fuse.auth.openPaths";
    public static final String KEYS_ENABLED = "fuse.auth.keys.enabled";
    public static final String CACHE_SECONDS = "fuse.auth.keys.cacheSeconds";
    public static final List<String> DEFAULT_OPEN_PATHS = Collections.singletonList("/fuse/health");
    public static final int DEFAULT_CACHE_SECONDS = 60;

    public static final class User {
        public final String name;
        public final Role role;
        public final String passwordHash;

        public User(String name, Role role, String passwordHash) {
            this.name = name;
            this.role = role;
            this.passwordHash = passwordHash;
        }
    }

    private final boolean enabled;
    private final Map<String, User> users;
    private final List<String> openPaths;
    private final boolean keysEnabled;
    private final int cacheSeconds;

    public AuthSettings(boolean enabled, List<User> users, List<String> openPaths, boolean keysEnabled, int cacheSeconds) {
        this.enabled = enabled;
        Map<String, User> byName = new LinkedHashMap<>();
        for (User user : users) byName.put(user.name, user);
        this.users = Collections.unmodifiableMap(byName);
        this.openPaths = Collections.unmodifiableList(new ArrayList<>(openPaths));
        this.keysEnabled = keysEnabled;
        this.cacheSeconds = cacheSeconds;
    }

    public static AuthSettings disabled() {
        return new AuthSettings(false, Collections.emptyList(), DEFAULT_OPEN_PATHS, true, DEFAULT_CACHE_SECONDS);
    }

    /**
     * reads and checks the settings; with authentication on, a user without a usable password hash (an unset
     * environment variable, say) or no way to sign in at all is a start-up error, never an open engine
     *
     * @throws IllegalStateException on a configuration that can't be used
     */
    public static AuthSettings from(Config config) {
        boolean enabled = config.hasPath(ENABLED) && config.getBoolean(ENABLED);
        List<String> openPaths = config.hasPath(OPEN_PATHS) ? config.getStringList(OPEN_PATHS) : DEFAULT_OPEN_PATHS;
        boolean keysEnabled = !config.hasPath(KEYS_ENABLED) || config.getBoolean(KEYS_ENABLED);
        int cacheSeconds = config.hasPath(CACHE_SECONDS) ? config.getInt(CACHE_SECONDS) : DEFAULT_CACHE_SECONDS;
        if (cacheSeconds < 0) throw new IllegalStateException(CACHE_SECONDS + " must be 0 or more");
        List<User> users = new ArrayList<>();
        if (enabled && config.hasPath(USERS)) {
            for (Config user : config.getConfigList(USERS)) {
                String name = user.hasPath("name") ? user.getString("name") : null;
                if (name == null || name.trim().isEmpty())
                    throw new IllegalStateException(USERS + ": every user needs a name");
                Role role;
                try {
                    role = Role.of(user.hasPath("role") ? user.getString("role") : null);
                } catch (IllegalArgumentException e) {
                    throw new IllegalStateException(USERS + ": user '" + name + "': " + e.getMessage());
                }
                if (!user.hasPath("passwordHash") || user.getString("passwordHash").trim().isEmpty())
                    throw new IllegalStateException(USERS + ": user '" + name + "' has no passwordHash "
                            + "(is the environment variable it reads set?)");
                String hash = user.getString("passwordHash").trim();
                try {
                    PasswordHash.validate(hash);
                } catch (IllegalArgumentException e) {
                    throw new IllegalStateException(USERS + ": user '" + name + "': " + e.getMessage());
                }
                users.add(new User(name, role, hash));
            }
        }
        if (enabled && users.isEmpty() && !keysEnabled)
            throw new IllegalStateException(ENABLED + " = true with no user in " + USERS + " and "
                    + KEYS_ENABLED + " = false: nobody could sign in");
        return new AuthSettings(enabled, users, openPaths, keysEnabled, cacheSeconds);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public Map<String, User> getUsers() {
        return users;
    }

    public List<String> getOpenPaths() {
        return openPaths;
    }

    public boolean isKeysEnabled() {
        return keysEnabled;
    }

    public int getCacheSeconds() {
        return cacheSeconds;
    }
}
