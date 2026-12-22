package com.yangdb.fuse.unipop.schemaProviders;

/*-
 * #%L
 * fuse-dv-unipop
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

import com.fasterxml.jackson.databind.ObjectMapper;
import org.opensearch.common.settings.Settings;
import org.opensearch.common.xcontent.json.JsonXContent;
import org.opensearch.core.xcontent.DeprecationHandler;
import org.opensearch.core.xcontent.NamedXContentRegistry;
import org.opensearch.core.xcontent.XContentParser;
import org.opensearch.index.query.AbstractQueryBuilder;
import org.opensearch.index.query.QueryBuilder;
import org.opensearch.search.SearchModule;

import java.util.Collections;

/**
 * ROADMAP F51.1: parses a Filter entity's {@code query} (as read from the index provider JSON) into an OpenSearch
 * {@link QueryBuilder}, once, when the schema is built. The allow-list is checked before
 * ({@code IndexProviderRules}); a fragment OpenSearch itself can't parse is refused here.
 */
public final class FilterQueries {
    private static volatile NamedXContentRegistry registry;

    private FilterQueries() {
    }

    public static QueryBuilder parse(Object query) {
        try {
            String json = new ObjectMapper().writeValueAsString(query);
            try (XContentParser parser = JsonXContent.jsonXContent.createParser(registry(),
                    DeprecationHandler.THROW_UNSUPPORTED_OPERATION, json)) {
                return AbstractQueryBuilder.parseInnerQueryBuilder(parser);
            }
        } catch (Exception e) {
            throw new IllegalArgumentException("the filter query can't be parsed: " + e.getMessage(), e);
        }
    }

    private static NamedXContentRegistry registry() {
        if (registry == null) {
            synchronized (FilterQueries.class) {
                if (registry == null) {
                    registry = new NamedXContentRegistry(
                            new SearchModule(Settings.EMPTY, Collections.emptyList()).getNamedXContents());
                }
            }
        }
        return registry;
    }
}
