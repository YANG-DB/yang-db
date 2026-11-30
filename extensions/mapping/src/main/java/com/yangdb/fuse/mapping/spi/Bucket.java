package com.yangdb.fuse.mapping.spi;

/*-
 * #%L
 * fuse-extension-mapping
 * %%
 * Copyright (C) 2016 - 2026 The YangDb Graph Database Project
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

/** A value (or, for {@link EvidenceSource#pairs}, two values) and the number of documents that have it. */
public class Bucket {
    public final Object key;
    public final Object second;
    public final long count;

    public Bucket(Object key, long count) {
        this(key, null, count);
    }

    public Bucket(Object key, Object second, long count) {
        this.key = key;
        this.second = second;
        this.count = count;
    }

    public String keyAsString() {
        return String.valueOf(key);
    }
}
