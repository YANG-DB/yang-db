package com.yangdb.fuse.executor.projection;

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

import com.yangdb.fuse.executor.opensearch.ElasticIndexProviderMappingFactory;
import com.yangdb.fuse.model.ontology.Ontology;
import org.opensearch.ResourceAlreadyExistsException;
import org.opensearch.action.admin.indices.template.get.GetIndexTemplatesResponse;
import org.opensearch.action.search.SearchResponse;
import org.opensearch.action.support.IndicesOptions;
import org.opensearch.cluster.metadata.IndexTemplateMetadata;
import org.opensearch.index.IndexNotFoundException;
import org.opensearch.index.query.QueryBuilders;
import org.opensearch.search.SearchHit;
import org.opensearch.transport.client.Client;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static com.yangdb.fuse.model.GlobalConstants.ProjectionConfigs.PROJECTION;
import static com.yangdb.fuse.model.GlobalConstants.ProjectionConfigs.QUERY_ID;

/**
 * Where a query's saved results live (ROADMAP F22.3): one index per ontology, {@code projection_<ontology>}, mapped
 * from that ontology, so the aggregate call can use nested aggregations for any ontology's saved rows. Before 0.13
 * every ontology wrote to one {@code projection} index mapped from the assembly ontology (Dragons); rows saved there
 * are still read, since reads find a query's rows by its id across {@code projection*}.
 */
public final class ProjectionIndex {
    private static final Logger logger = LoggerFactory.getLogger(ProjectionIndex.class);

    /** every saved-results index: the per-ontology ones and the shared one of 0.12 and before */
    public static final String ALL = PROJECTION + "*";
    /** the shared index and its template, written before 0.13 */
    public static final String LEGACY = PROJECTION;
    /** reads over {@link #ALL}: no error when none exists yet */
    public static final IndicesOptions READ_OPTIONS = IndicesOptions.lenientExpandOpen();

    private ProjectionIndex() {
    }

    /**
     * The saved-results index of an ontology: {@code projection_} and the ontology's name, lower-cased, with anything
     * an index name can't hold replaced by {@code _}.
     */
    public static String name(String ontology) {
        return PROJECTION + "_" + ontology.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_");
    }

    /**
     * Makes sure the ontology's saved-results index exists, with its mapping, and returns its name. An existing index
     * gets the ontology's mapping again: new types are added; a change OpenSearch can't apply to existing fields is
     * logged and the index is used as it is.
     */
    public static String ensure(Client client, Ontology ontology) {
        String index = name(ontology.getOnt());
        Map<String, Object> mapping = ElasticIndexProviderMappingFactory.projectionMapping(ontology);
        boolean exists = client.admin().indices().prepareExists(index).get().isExists();
        if (!exists) {
            dropLegacyTemplate(client);
            try {
                client.admin().indices().prepareCreate(index)
                        .setSettings(ElasticIndexProviderMappingFactory.projectionSettings())
                        .setMapping(mapping)
                        .get();
                return index;
            } catch (ResourceAlreadyExistsException e) {
                // created by another cursor in the meantime: update its mapping below
            }
        }
        try {
            client.admin().indices().preparePutMapping(index).setSource(mapping).get();
        } catch (RuntimeException e) {
            logger.warn("could not update the mapping of {} to ontology {}: {}", index, ontology.getOnt(), e.getMessage());
        }
        return index;
    }

    /**
     * The index holding a query's saved rows, found from the rows themselves (the query may have expired). A query
     * saved again after an upgrade may have rows in both the shared index and its ontology's: the ontology's wins.
     */
    public static Optional<String> of(Client client, String queryId) {
        try {
            SearchResponse response = client.prepareSearch(ALL)
                    .setIndicesOptions(READ_OPTIONS)
                    .setQuery(QueryBuilders.termQuery(QUERY_ID, queryId))
                    .setFetchSource(false)
                    .setSize(20)
                    .get();
            Optional<String> found = Optional.empty();
            for (SearchHit hit : response.getHits().getHits()) {
                if (!LEGACY.equals(hit.getIndex())) {
                    return Optional.of(hit.getIndex());
                }
                found = Optional.of(hit.getIndex());
            }
            if (found.isPresent()) {
                return found;
            }
            // the first hits were all in the shared index: is there a per-ontology one too?
            SearchResponse other = client.prepareSearch(ALL)
                    .setIndicesOptions(READ_OPTIONS)
                    .setQuery(QueryBuilders.boolQuery()
                            .filter(QueryBuilders.termQuery(QUERY_ID, queryId))
                            .mustNot(QueryBuilders.termQuery("_index", LEGACY)))
                    .setFetchSource(false)
                    .setSize(1)
                    .get();
            return other.getHits().getHits().length > 0 ? Optional.of(other.getHits().getHits()[0].getIndex()) : Optional.empty();
        } catch (IndexNotFoundException e) {
            return Optional.empty();
        }
    }

    /**
     * The template 0.12 and before wrote for the shared index matches {@code projection*}, so it would also apply its
     * mapping (the assembly ontology's) to every per-ontology index. It is YANG-DB's own; removed before the first
     * per-ontology index is created. Rows already in the shared index keep their mapping.
     */
    private static void dropLegacyTemplate(Client client) {
        try {
            GetIndexTemplatesResponse templates = client.admin().indices().prepareGetTemplates(LEGACY).get();
            for (IndexTemplateMetadata t : templates.getIndexTemplates()) {
                if (LEGACY.equals(t.name()) && t.patterns().contains(ALL)) {
                    client.admin().indices().prepareDeleteTemplate(LEGACY).get();
                    logger.info("removed the shared projection template of YANG-DB 0.12 and before (pattern {})", ALL);
                }
            }
        } catch (RuntimeException e) {
            logger.warn("could not check for the shared projection template: {}", e.getMessage());
        }
    }
}
