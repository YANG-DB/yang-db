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

/** Where a property's value is read: a field of the documents, and the property's ontology type. */
public class PropertyRef {
    public String field;
    public String type;
    /** for a derived entity's property: the share of key values with one value of the field (1.0: always) */
    public Double consistency;

    public PropertyRef(String field, String type) {
        this.field = field;
        this.type = type;
    }
}
