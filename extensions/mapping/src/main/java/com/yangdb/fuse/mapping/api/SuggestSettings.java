package com.yangdb.fuse.mapping.api;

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
 * The thresholds the rules use. Every field has a default; a request may override any of them. See
 * docs/spec/mapping/SPEC.md, "Settings".
 */
public class SuggestSettings {
    /** distinct values sampled per key field, for link and overlap tests */
    public int sampleValues = 200;
    /** key values checked when testing which fields a key determines */
    public int dependencyBuckets = 100;
    /** share of sampled values that must be another entity's ids for a link (medium confidence) */
    public double linkCoverage = 0.8;
    /** share for a high-confidence link */
    public double strongLinkCoverage = 0.95;
    /** share of key values with one value of a field, for the field to be the key's property */
    public double dependencyShare = 0.98;
    /** a lower share still kept as a property, reported as "nearly determined" */
    public double nearDependencyShare = 0.9;
    /** share of distinct values per document for a field to be unique (an id field) */
    public double uniqueShare = 0.98;
    /** at most this share of distinct values per document for a field to be a key (values repeat) */
    public double keyShare = 0.5;
    /** share of the smaller value sample two key fields must share to be one entity */
    public double valueOverlap = 0.5;
    /** recommendations (F32.3): an entity type with more than this many vertices is not a good place to start a query unfiltered */
    public long largeType = 10000;

    public SuggestSettings() {
    }
}
