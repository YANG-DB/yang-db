package com.yangdb.fuse.model;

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

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * The project version this engine was built from, read from {@code yangdb-version.properties} (Maven filters
 * {@code ${project.version}} into it). {@code "unknown"} when the file is missing or not filtered (an IDE build).
 * The file is the engine's (fuse-service); this class sits in fuse-model so the index-provider rules can read it.
 */
public final class BuildVersion {
    private static final String RESOURCE = "/yangdb-version.properties";
    public static final String UNKNOWN = "unknown";

    private BuildVersion() {
    }

    public static String get() {
        return read(RESOURCE);
    }

    static String read(String resource) {
        try (InputStream in = BuildVersion.class.getResourceAsStream(resource)) {
            if (in == null) {
                return UNKNOWN;
            }
            Properties props = new Properties();
            props.load(in);
            String version = props.getProperty("version", "").trim();
            return version.isEmpty() || version.contains("${") ? UNKNOWN : version;
        } catch (IOException e) {
            return UNKNOWN;
        }
    }
}
