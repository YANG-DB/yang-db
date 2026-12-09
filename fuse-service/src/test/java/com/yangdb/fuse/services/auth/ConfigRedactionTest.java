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

import com.typesafe.config.ConfigFactory;
import org.junit.Assert;
import org.junit.Test;

import java.util.List;
import java.util.Map;

public class ConfigRedactionTest {
    @Test
    @SuppressWarnings("unchecked")
    public void testSecretsAreHiddenAndTheRestKept() {
        Map<String, Object> config = ConfigFactory.parseString(
                "fuse.auth.users = [ { name = admin, role = admin, passwordHash = \"pbkdf2-sha256$1$AA==$AA==\" } ]\n" +
                "opensearch.auth.password = hunter2\n" +
                "opensearch.hosts = [ opensearch ]\n" +
                "aws.AWS_SECRET_ACCESS_KEY = abc\n" +
                "some.Token = t\n" +
                "fuse.auth.keys.cacheSeconds = 60\n" +
                "application.port = 8888").root().unwrapped();
        Map<String, Object> out = ConfigRedaction.redact(config);
        String text = out.toString();
        for (String secret : new String[]{"pbkdf2", "hunter2", "abc", "=t"})
            Assert.assertFalse(secret + " leaked: " + text, text.contains(secret));
        Map<String, Object> fuse = (Map<String, Object>) out.get("fuse");
        Map<String, Object> auth = (Map<String, Object>) fuse.get("auth");
        Map<String, Object> admin = ((List<Map<String, Object>>) auth.get("users")).get(0);
        Assert.assertEquals("admin", admin.get("name"));
        Assert.assertEquals(ConfigRedaction.REDACTED, admin.get("passwordHash"));
        Assert.assertEquals("a key named 'keys' is hidden whole", ConfigRedaction.REDACTED, auth.get("keys"));
        Assert.assertEquals(8888, ((Map<String, Object>) out.get("application")).get("port"));
        Assert.assertTrue(text.contains("opensearch"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testOpenSearchAuthPasswordIsHiddenButTypeAndUserKept() {
        // F1b's opensearch.auth.* keys, as GET /fuse/internal/config would show them
        Map<String, Object> redacted = ConfigRedaction.redact(ConfigFactory.parseString(
                "opensearch.auth { type = basic, username = yangdb, password = \"s3cr3t\", region = eu-west-1, service = es }")
                .root().unwrapped());
        Map<String, Object> auth = (Map<String, Object>) ((Map<String, Object>) redacted.get("opensearch")).get("auth");
        Assert.assertEquals(ConfigRedaction.REDACTED, auth.get("password"));
        Assert.assertEquals("basic", auth.get("type"));
        Assert.assertEquals("yangdb", auth.get("username"));
        Assert.assertEquals("eu-west-1", auth.get("region"));
        Assert.assertFalse(redacted.toString().contains("s3cr3t"));
    }
}
