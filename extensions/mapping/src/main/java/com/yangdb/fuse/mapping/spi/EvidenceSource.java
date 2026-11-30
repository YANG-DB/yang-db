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

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * What the rules may ask of the data: mappings, counts and aggregations over indices. Nothing here returns documents;
 * the most a rule sees of the data is a sample of a field's values. {@code OpenSearchEvidenceSource} answers from a
 * cluster; {@code InMemoryEvidenceSource} from documents in memory (tests, offline runs).
 * <p>
 * Field paths use dots ({@code entityA.id}). A field inside a nested object belongs to that object: aggregations over
 * it are not asked for.
 */
public interface EvidenceSource {
    /** the indices the names and patterns resolve to, without system indices, sorted */
    List<String> resolve(Collection<String> patterns);

    /** the index's fields, by path */
    Map<String, FieldInfo> fields(String index);

    /** the number of documents */
    long count(String index);

    /** distinct values and documents with a value, per field; only for aggregatable, non-nested fields */
    Map<String, FieldStats> stats(String index, Collection<String> fields);

    /**
     * The most frequent values of a field, with their document counts, among the documents that match every
     * {@code filters} entry exactly (field -> value). Empty values are left out.
     */
    List<Bucket> terms(String index, String field, int size, Map<String, Object> filters);

    /** how many of {@code values} occur in {@code index.field} */
    long distinctMatching(String index, String field, Collection<?> values);

    /**
     * For the {@code buckets} most frequent values of {@code key} held by at least two documents: the share of them
     * for which each candidate field has at most one value. 1.0 means the key determines the candidate; a value held
     * by one document determines everything trivially, so those don't count. 0 when no value repeats.
     */
    Map<String, Double> determined(String index, String key, Collection<String> candidates, int buckets);

    /** the combinations of two fields' values, with counts, among the documents matching {@code filters} */
    List<Bucket> pairs(String index, String first, String second, int size, Map<String, Object> filters);
}
