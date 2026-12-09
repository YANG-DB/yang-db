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

public class PasswordHashTest {
    /**
     * made by Python: hashlib.pbkdf2_hmac('sha256', b'correct horse', bytes(range(16)), 1000), base64
     */
    private static final String PYTHON_HASH =
            "pbkdf2-sha256$1000$AAECAwQFBgcICQoLDA0ODw==$yRTMTwbMbo9G0VfjobWqerzuuxe7BETNTErBbKKumGQ=";

    @Test
    public void testAHashMadeByPythonVerifies() {
        Assert.assertTrue(PasswordHash.verify("correct horse", PYTHON_HASH));
        Assert.assertFalse(PasswordHash.verify("correct horse ", PYTHON_HASH));
    }

    @Test
    public void testJavaMakesTheSameHashAsPython() {
        byte[] salt = new byte[16];
        for (int i = 0; i < salt.length; i++) salt[i] = (byte) i;
        Assert.assertEquals(PYTHON_HASH, PasswordHash.hash("correct horse", salt, 1000));
    }

    @Test
    public void testARandomSaltedHashUsesTheDefaultIterationsAndVerifies() {
        String hash = PasswordHash.hash("s3cret");
        Assert.assertTrue(hash.startsWith("pbkdf2-sha256$" + PasswordHash.DEFAULT_ITERATIONS + "$"));
        Assert.assertTrue(PasswordHash.verify("s3cret", hash));
        Assert.assertFalse(PasswordHash.verify("S3cret", hash));
        Assert.assertNotEquals("a new salt each time", hash, PasswordHash.hash("s3cret"));
    }

    @Test
    public void testAMalformedHashIsRefusedWithoutEchoingIt() {
        for (String bad : new String[]{null, "", "plain-password", "sha1$1$AA==$AA==", "pbkdf2-sha256$x$AA==$AA==",
                "pbkdf2-sha256$1000$!!$AA=="}) {
            try {
                PasswordHash.validate(bad);
                Assert.fail("accepted " + bad);
            } catch (IllegalArgumentException e) {
                Assert.assertTrue(bad == null || bad.isEmpty() || !e.getMessage().contains(bad));
            }
        }
    }
}
