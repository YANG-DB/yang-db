package com.yangdb.fuse.dispatcher.ontology;

/*-
 * #%L
 * fuse-core
 * %%
 * Copyright (C) 2016 - 2019 The YangDb Graph Database Project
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



import com.yangdb.fuse.model.schema.IndexProvider;

import java.util.Collection;
import java.util.Optional;

/**
 * Created by lior.perry on 3/16/2017.
 */
public interface IndexProviderFactory {
    Optional<IndexProvider> get(String id);

    Collection<IndexProvider> getAll();

    IndexProvider add(IndexProvider provider);

    /**
     * the version of the ontology's provider on this engine: it changes when the provider is registered again, so a
     * schema built from an older provider can be rebuilt (F51.1). Checked per query.
     */
    default long version(String id) {
        return 0L;
    }
}
