package com.yangdb.fuse.services;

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

public class BuildVersionTest {
    @Test
    public void testBuildVersionIsTheFilteredProjectVersion() {
        String version = BuildVersion.get();
        Assert.assertFalse(version.contains("${"));
        Assert.assertNotEquals(BuildVersion.UNKNOWN, version);
        Assert.assertTrue(version, version.matches("\\d+\\.\\d+\\.\\d+.*"));
    }

    @Test
    public void testAFilteredFileGivesItsVersion() {
        Assert.assertEquals("1.2.3", BuildVersion.read("/filtered-version.properties"));
    }

    @Test
    public void testAnUnfilteredFileGivesUnknown() {
        Assert.assertEquals(BuildVersion.UNKNOWN, BuildVersion.read("/unfiltered-version.properties"));
    }

    @Test
    public void testAMissingFileGivesUnknown() {
        Assert.assertEquals(BuildVersion.UNKNOWN, BuildVersion.read("/no-such-file.properties"));
    }
}
