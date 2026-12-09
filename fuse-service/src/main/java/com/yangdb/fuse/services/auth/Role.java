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

import java.util.Locale;

/**
 * The two roles of F1a: {@code read} reads and queries, {@code admin} may do everything.
 */
public enum Role {
    READ, ADMIN;

    public String label() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * true when a principal with this role may call a route that needs {@code required}
     */
    public boolean allows(Role required) {
        return this == ADMIN || required == READ;
    }

    /**
     * {@code read} or {@code admin}, any case
     *
     * @throws IllegalArgumentException for anything else
     */
    public static Role of(String value) {
        if (value != null) {
            for (Role role : values()) {
                if (role.label().equalsIgnoreCase(value.trim())) return role;
            }
        }
        throw new IllegalArgumentException("role must be 'read' or 'admin', not '" + value + "'");
    }
}
