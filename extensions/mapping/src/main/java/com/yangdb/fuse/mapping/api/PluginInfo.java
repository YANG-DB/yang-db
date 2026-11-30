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

/** One installed plugin of the mapping assistant, as {@code GET /fuse/mapping/plugins} lists it. */
public class PluginInfo {
    /** rule, namer, check or recommender */
    public String kind;
    public String name;
    public String description;
    /** for a rule: the phase it runs in */
    public String phase;
    /** for a rule: its order within the phase; for a namer: its priority */
    public int order;
    public String className;

    public PluginInfo() {
    }

    public PluginInfo(String kind, String name, String description, String phase, int order, String className) {
        this.kind = kind;
        this.name = name;
        this.description = description;
        this.phase = phase;
        this.order = order;
        this.className = className;
    }
}
