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

import com.yangdb.fuse.executor.resource.ApiKeyRecord;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

public class AuthenticatorTest {
    private static final String HASH =
            "pbkdf2-sha256$1000$AAECAwQFBgcICQoLDA0ODw==$yRTMTwbMbo9G0VfjobWqerzuuxe7BETNTErBbKKumGQ=";
    private InMemoryApiKeyStore store;
    private AtomicLong now;
    private ApiKeys.Key key;

    @Before
    public void setUp() {
        store = new InMemoryApiKeyStore();
        now = new AtomicLong(1_000_000L);
        key = ApiKeys.generate();
        store.create(new ApiKeyRecord(key.id, "etl", "read", ApiKeys.sha256Hex(key.secret), 1L, "admin", 2_000_000L, null, null));
    }

    private Authenticator authenticator(int cacheSeconds) {
        return new Authenticator(new AuthSettings(true,
                Arrays.asList(new AuthSettings.User("admin", Role.ADMIN, HASH)),
                AuthSettings.DEFAULT_OPEN_PATHS, true, cacheSeconds), () -> store, now::get);
    }

    private static String basic(String user, String password) {
        return "Basic " + Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void testBasicUser() {
        Authenticator auth = authenticator(60);
        AuthPrincipal admin = auth.authenticate(basic("admin", "correct horse"), "test").get();
        Assert.assertEquals("admin", admin.getName());
        Assert.assertEquals(Role.ADMIN, admin.getRole());
        Assert.assertEquals(AuthPrincipal.BASIC, admin.getType());
        Assert.assertFalse(auth.authenticate(basic("admin", "wrong"), "test").isPresent());
        Assert.assertFalse(auth.authenticate(basic("nobody", "correct horse"), "test").isPresent());
        Assert.assertFalse(auth.authenticate("Basic !!!", "test").isPresent());
        Assert.assertFalse(auth.authenticate("Basic " + Base64.getEncoder().encodeToString("nocolon".getBytes()), "test").isPresent());
        Assert.assertFalse(auth.authenticate("Bearer xyz", "test").isPresent());
        Assert.assertFalse(auth.authenticate("Basic", "test").isPresent());
        Assert.assertFalse(auth.authenticate(null, "test").isPresent());
    }

    @Test
    public void testApiKey() {
        Authenticator auth = authenticator(60);
        AuthPrincipal principal = auth.authenticate("ApiKey " + key.value(), "test").get();
        Assert.assertEquals("etl", principal.getName());
        Assert.assertEquals(Role.READ, principal.getRole());
        Assert.assertEquals(key.id, principal.getKeyId());
        Assert.assertFalse("wrong secret", auth.authenticate("ApiKey ydb_" + key.id + "_x" + key.secret, "test").isPresent());
        Assert.assertFalse("unknown id", auth.authenticate("ApiKey ydb_00ff_" + key.secret, "test").isPresent());
        Assert.assertFalse("malformed", auth.authenticate("ApiKey " + key.secret, "test").isPresent());
        Assert.assertFalse("the header scheme is ApiKey only, not Bearer", auth.authenticate("Bearer " + key.value(), "test").isPresent());
    }

    @Test
    public void testAnExpiredKeyIsRefused() {
        Authenticator auth = authenticator(60);
        now.set(2_000_000L);
        Assert.assertFalse(auth.authenticate("ApiKey " + key.value(), "test").isPresent());
    }

    @Test
    public void testRevocationWaitsForTheCacheElsewhereButIsImmediateWhereRevoked() {
        Authenticator here = authenticator(60);
        Authenticator otherTask = authenticator(60);
        Assert.assertTrue(here.authenticate("ApiKey " + key.value(), "test").isPresent());
        Assert.assertTrue(otherTask.authenticate("ApiKey " + key.value(), "test").isPresent());
        store.revoke(key.id, now.get());
        here.invalidate(key.id);
        Assert.assertFalse("the task that revoked forgets the key at once", here.authenticate("ApiKey " + key.value(), "test").isPresent());
        Assert.assertTrue("another task keeps its cached lookup until cacheSeconds pass", otherTask.authenticate("ApiKey " + key.value(), "test").isPresent());
    }

    @Test
    public void testCacheSecondsZeroLooksUpEveryRequest() {
        Authenticator auth = authenticator(0);
        auth.authenticate("ApiKey " + key.value(), "test");
        auth.authenticate("ApiKey " + key.value(), "test");
        Assert.assertEquals(2, store.gets.get());
        store.revoke(key.id, now.get());
        Assert.assertFalse(auth.authenticate("ApiKey " + key.value(), "test").isPresent());

        Authenticator cached = authenticator(60);
        store.gets.set(0);
        cached.authenticate("ApiKey " + key.value(), "test");
        cached.authenticate("ApiKey " + key.value(), "test");
        Assert.assertEquals(1, store.gets.get());
    }

    @Test
    public void testLastUsedIsWrittenAtMostOncePerCachePeriod() {
        Authenticator auth = authenticator(60);
        for (int i = 0; i < 5; i++) auth.authenticate("ApiKey " + key.value(), "test");
        Assert.assertEquals(1, store.touches.get());
        Assert.assertEquals(Long.valueOf(now.get()), store.keys.get(key.id).getLastUsed());
        now.addAndGet(61_000L);
        auth.invalidate(key.id);
        auth.authenticate("ApiKey " + key.value(), "test");
        Assert.assertEquals(2, store.touches.get());
    }

    @Test
    public void testKeysCanBeTurnedOff() {
        Authenticator auth = new Authenticator(new AuthSettings(true,
                Arrays.asList(new AuthSettings.User("admin", Role.ADMIN, HASH)),
                AuthSettings.DEFAULT_OPEN_PATHS, false, 60), () -> store, now::get);
        Assert.assertEquals(Optional.empty(), auth.authenticate("ApiKey " + key.value(), "test"));
        Assert.assertEquals(0, store.gets.get());
    }
}
