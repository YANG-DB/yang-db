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
 * The phases a suggestion goes through, in this order. Every rule runs in one phase; within a phase, rules run by
 * {@link SuggestionRule#order()}.
 */
public enum Phase {
    /** claim indices by layout: YANG-DB's own (entity, relationship, partitioned, nested), one entity per document */
    DETECT,
    /** relationships from fields holding another entity's ids */
    LINK,
    /** key fields that are entities of their own, and the fields they determine */
    DERIVE,
    /** one entity for key fields with the same values; relationships to them */
    MERGE,
    /** names, and relationships of the same name made one type */
    NAME,
    /** last adjustments before the draft is written */
    FINISH
}
