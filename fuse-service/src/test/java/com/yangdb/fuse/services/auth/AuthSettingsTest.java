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
import com.typesafe.config.ConfigFactory;
import com.yangdb.fuse.services.FuseUtils;
import org.junit.Assert;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class AuthSettingsTest {
    private static final String HASH =
            "pbkdf2-sha256$1000$AAECAwQFBgcICQoLDA0ODw==$yRTMTwbMbo9G0VfjobWqerzuuxe7BETNTErBbKKumGQ=";

    @Test
    public void testOffByDefault() {
        AuthSettings settings = AuthSettings.from(ConfigFactory.empty());
        Assert.assertFalse(settings.isEnabled());
        Assert.assertEquals(AuthSettings.DEFAULT_OPEN_PATHS, settings.getOpenPaths());
        Assert.assertEquals(60, settings.getCacheSeconds());
        Assert.assertTrue(settings.isKeysEnabled());
    }

    @Test
    public void testUsersAreReadWhenEnabled() {
        AuthSettings settings = AuthSettings.from(ConfigFactory.parseString(
                "fuse.auth.enabled = true\n" +
                "fuse.auth.users = [ { name = admin, role = admin, passwordHash = \"" + HASH + "\" }," +
                " { name = bob, role = READ, passwordHash = \"" + HASH + "\" } ]\n" +
                "fuse.auth.openPaths = [ \"/fuse/health\", \"/fuse/metrics\" ]\n" +
                "fuse.auth.keys.cacheSeconds = 0"));
        Assert.assertTrue(settings.isEnabled());
        Assert.assertEquals(Role.ADMIN, settings.getUsers().get("admin").role);
        Assert.assertEquals(Role.READ, settings.getUsers().get("bob").role);
        Assert.assertEquals(2, settings.getOpenPaths().size());
        Assert.assertEquals(0, settings.getCacheSeconds());
    }

    @Test
    public void testAUserWithoutAHashIsAStartUpErrorNotAnOpenEngine() {
        assertRefused("fuse.auth.enabled = true\nfuse.auth.users = [ { name = admin, role = admin, passwordHash = ${?YANGDB_TEST_UNSET_VARIABLE_F1A} } ]",
                "has no passwordHash");
        assertRefused("fuse.auth.enabled = true\nfuse.auth.users = [ { name = admin, role = admin, passwordHash = \"plain\" } ]",
                "must look like");
        assertRefused("fuse.auth.enabled = true\nfuse.auth.users = [ { name = admin, role = owner, passwordHash = \"" + HASH + "\" } ]",
                "role must be");
        assertRefused("fuse.auth.enabled = true\nfuse.auth.keys.enabled = false", "nobody could sign in");
        assertRefused("fuse.auth.keys.cacheSeconds = -1", "0 or more");
    }

    @Test
    public void testUsersAreIgnoredWhileAuthIsOff() {
        AuthSettings settings = AuthSettings.from(ConfigFactory.parseString(
                "fuse.auth.users = [ { name = admin, role = admin, passwordHash = ${?YANGDB_TEST_UNSET_VARIABLE_F1A} } ]")
                .resolve());
        Assert.assertFalse(settings.isEnabled());
        Assert.assertTrue(settings.getUsers().isEmpty());
    }

    /**
     * "Not verified" in the F1 note: ${?VAR} on the engine's config load path. FuseUtils.loadConfig resolves it from the
     * environment (HOME is set in every test run), and an unset variable leaves the key out.
     */
    @Test
    public void testEnvironmentSubstitutionOnTheConfigLoadPath() throws Exception {
        Assert.assertNotNull("this test needs HOME in the environment", System.getenv("HOME"));
        File file = File.createTempFile("auth", ".conf");
        file.deleteOnExit();
        Files.write(file.toPath(), ("a.fromEnv = ${?HOME}\na.unset = ${?YANGDB_TEST_UNSET_VARIABLE_F1A}\n" +
                "a.plain = 1\n").getBytes(StandardCharsets.UTF_8));
        Config config = FuseUtils.loadConfig(file, "activeProfile");
        Assert.assertTrue(config.isResolved());
        Assert.assertEquals(System.getenv("HOME"), config.getString("a.fromEnv"));
        Assert.assertFalse(config.hasPath("a.unset"));
        Assert.assertEquals(1, config.getInt("a.plain"));
        Assert.assertEquals("activeProfile", config.getString("application.profile"));
    }

    private static void assertRefused(String hocon, String message) {
        try {
            AuthSettings.from(ConfigFactory.parseString(hocon).resolve());
            Assert.fail("accepted: " + hocon);
        } catch (IllegalStateException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains(message));
        }
    }
}
