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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;

/**
 * The API key format {@code ydb_<id>_<secret>}: {@code id} is 16 hex characters (the document id), {@code secret} is
 * 32 random bytes, base64url. The {@code ydb_} prefix lets secret scanners find leaked keys. Only the SHA-256 of the
 * secret is stored: the secret is random, so a fast hash is enough.
 */
public final class ApiKeys {
    public static final String PREFIX = "ydb_";
    private static final SecureRandom RANDOM = new SecureRandom();

    private ApiKeys() {
    }

    public static final class Key {
        public final String id;
        public final String secret;

        Key(String id, String secret) {
            this.id = id;
            this.secret = secret;
        }

        /**
         * the whole key, as the client sends it
         */
        public String value() {
            return PREFIX + id + "_" + secret;
        }
    }

    public static Key generate() {
        byte[] id = new byte[8];
        byte[] secret = new byte[32];
        RANDOM.nextBytes(id);
        RANDOM.nextBytes(secret);
        StringBuilder hex = new StringBuilder();
        for (byte b : id) hex.append(String.format("%02x", b));
        return new Key(hex.toString(), Base64.getUrlEncoder().withoutPadding().encodeToString(secret));
    }

    /**
     * splits a key into its id and secret; empty when it is not of the form {@code ydb_<id>_<secret>}
     */
    public static Optional<Key> parse(String value) {
        if (value == null || !value.startsWith(PREFIX)) return Optional.empty();
        String rest = value.substring(PREFIX.length());
        int separator = rest.indexOf('_');
        if (separator <= 0 || separator == rest.length() - 1) return Optional.empty();
        String id = rest.substring(0, separator);
        if (!id.matches("[0-9a-f]{1,64}")) return Optional.empty();
        return Optional.of(new Key(id, rest.substring(separator + 1)));
    }

    public static String sha256Hex(String value) {
        StringBuilder hex = new StringBuilder();
        for (byte b : sha256(value)) hex.append(String.format("%02x", b));
        return hex.toString();
    }

    static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * true when {@code secret} hashes to {@code storedHex}; compared in constant time
     */
    public static boolean matches(String secret, String storedHex) {
        if (storedHex == null) return false;
        return MessageDigest.isEqual(sha256Hex(secret).getBytes(StandardCharsets.US_ASCII),
                storedHex.getBytes(StandardCharsets.US_ASCII));
    }
}
