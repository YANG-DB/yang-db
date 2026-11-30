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

/**
 * A step of a suggestion. Rules are found with {@link java.util.ServiceLoader} (list the class in
 * {@code META-INF/services/com.yangdb.fuse.mapping.spi.SuggestionRule}) and run by phase, then order. A rule reads
 * the data through {@link SuggestionContext#evidence()} and changes {@link SuggestionContext#draft()}; it should
 * record the evidence for what it adds ({@link SuggestionContext#evidence(String, com.yangdb.fuse.mapping.api.Confidence,
 * String, java.util.Map)}).
 * <p>
 * The built-in rules use orders 100, 200, …; a plugin rule placed between two of them uses a value in between. A rule
 * replaces a built-in one by using its {@link #name()}: the one loaded last wins (see docs/spec/mapping/SPEC.md).
 */
public interface SuggestionRule {
    /** a stable name, unique among rules ({@code native-layout}, {@code event-index}, …) */
    String name();

    Phase phase();

    int order();

    /** one sentence, for the plugin listing */
    default String description() {
        return "";
    }

    void apply(SuggestionContext context);
}
