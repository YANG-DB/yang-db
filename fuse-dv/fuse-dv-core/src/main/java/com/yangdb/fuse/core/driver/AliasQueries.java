package com.yangdb.fuse.core.driver;

/*-
 * #%L
 * fuse-dv-core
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

import org.opensearch.action.support.IndicesOptions;
import org.opensearch.cluster.metadata.AliasMetadata;
import org.opensearch.index.query.BoolQueryBuilder;
import org.opensearch.index.query.QueryBuilders;
import org.opensearch.transport.client.Client;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Q151: a Point in Time opened on an index by two names, such as a filtered alias and the index, has lost the alias's
 * filter: OpenSearch merges what the names show. Its searches name no index, so the engine puts the filter back.
 */
final class AliasQueries {
    private AliasQueries() {
    }

    /** per filtered alias among the names, the query of the documents it shows; the Point in Time of one name keeps its filter */
    static Map<String, String> of(Client client, Collection<String> names) {
        if (names.size() < 2) {
            return Collections.emptyMap();
        }
        Map<String, BoolQueryBuilder> shown = new HashMap<>();
        Set<String> filtered = new HashSet<>();
        client.admin().indices().prepareGetIndex().setIndices(names.toArray(new String[0]))
                .setIndicesOptions(IndicesOptions.LENIENT_EXPAND_OPEN).get().aliases().forEach((index, aliases) -> {
                    for (AliasMetadata alias : aliases) {
                        BoolQueryBuilder ofIndex = QueryBuilders.boolQuery().filter(QueryBuilders.termQuery("_index", index));
                        if (alias.filteringRequired()) {
                            ofIndex.filter(QueryBuilders.wrapperQuery(alias.filter().string()));
                            filtered.add(alias.alias());
                        }
                        shown.computeIfAbsent(alias.alias(), name -> QueryBuilders.boolQuery().minimumShouldMatch(1)).should(ofIndex);
                    }
                });
        return names.stream().filter(filtered::contains).collect(Collectors.toMap(name -> name, name -> shown.get(name).toString()));
    }
}
