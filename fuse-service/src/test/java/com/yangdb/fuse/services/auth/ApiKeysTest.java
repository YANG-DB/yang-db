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

import org.junit.Assert;
import org.junit.Test;

public class ApiKeysTest {
    @Test
    public void testAGeneratedKeyHasThePrefixAndParsesBack() {
        ApiKeys.Key key = ApiKeys.generate();
        Assert.assertTrue(key.value().startsWith("ydb_" + key.id + "_"));
        Assert.assertTrue(key.id.matches("[0-9a-f]{16}"));
        Assert.assertEquals("32 bytes, base64url without padding", 43, key.secret.length());
        ApiKeys.Key parsed = ApiKeys.parse(key.value()).get();
        Assert.assertEquals(key.id, parsed.id);
        Assert.assertEquals(key.secret, parsed.secret);
        Assert.assertNotEquals(key.value(), ApiKeys.generate().value());
    }

    @Test
    public void testASecretWithUnderscoresParses() {
        ApiKeys.Key parsed = ApiKeys.parse("ydb_0a1b_se_cr_et").get();
        Assert.assertEquals("0a1b", parsed.id);
        Assert.assertEquals("se_cr_et", parsed.secret);
    }

    @Test
    public void testMalformedKeysAreRefused() {
        for (String bad : new String[]{null, "", "ydb_", "ydb_abc", "ydb__secret", "ydb_abc_", "xyz_abc_secret",
                "ydb_NOTHEX_secret"}) {
            Assert.assertFalse(String.valueOf(bad), ApiKeys.parse(bad).isPresent());
        }
    }

    @Test
    public void testOnlyTheSha256OfTheSecretIsCompared() {
        String hash = ApiKeys.sha256Hex("secret");
        Assert.assertEquals("2bb80d537b1da3e38bd30361aa855686bde0eacd7162fef6a25fe97bf527a25b", hash);
        Assert.assertTrue(ApiKeys.matches("secret", hash));
        Assert.assertFalse(ApiKeys.matches("Secret", hash));
        Assert.assertFalse(ApiKeys.matches("secret", null));
    }
}
