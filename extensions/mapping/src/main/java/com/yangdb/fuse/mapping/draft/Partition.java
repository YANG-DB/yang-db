package com.yangdb.fuse.mapping.draft;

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

/** How a type's documents are spread over indices. */
public class Partition {
    public static final Partition STATIC = new Partition("static", null, null, null);
    public static final Partition NESTED = new Partition("nested", null, null, null);

    /** static, time or nested */
    public final String kind;
    /** time: the date field the documents are split by */
    public final String field;
    /** time: the indices' common name ({@code idx_fire}) and their name format ({@code idx_fire_%s}) */
    public final String prefix;
    public final String indexFormat;

    public Partition(String kind, String field, String prefix, String indexFormat) {
        this.kind = kind;
        this.field = field;
        this.prefix = prefix;
        this.indexFormat = indexFormat;
    }

    public static Partition time(String field, String prefix, String indexFormat) {
        return new Partition("time", field, prefix, indexFormat);
    }

    public boolean isTime() {
        return "time".equals(kind);
    }
}
