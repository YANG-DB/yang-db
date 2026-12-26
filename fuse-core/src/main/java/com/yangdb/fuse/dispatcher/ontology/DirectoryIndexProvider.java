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



import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.model.BuildVersion;
import com.yangdb.fuse.model.schema.Entity;
import com.yangdb.fuse.model.schema.IndexProvider;
import com.yangdb.fuse.model.schema.IndexProviderRules;
import com.yangdb.fuse.model.schema.Relation;

import java.net.URISyntaxException;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The index providers of a directory's *.conf files, read at startup. A provider's file is found by the "ontology" in
 * it, not by its name; when two files hold one ontology, the last by file name wins. {@link #add} writes to the
 * directory, so a restart on the same disk reads the provider back (Q86).
 *
 * Created by roman.margolis on 02/10/2017.
 */
public class DirectoryIndexProvider implements IndexProviderFactory {
    //region Constructors
    public DirectoryIndexProvider(String dirName) throws URISyntaxException {
        this.directory = new ProviderDirectory(dirName, "index provider", "IndexProvider.conf");
        this.directory.readAll(file -> {
            // F51.1: a mapping this engine doesn't understand is refused, not read as something else
            IndexProvider provider = IndexProviderRules.validate(mapper.readValue(file, IndexProvider.class), BuildVersion.get());
            this.map.put(provider.getOntology(), provider);
            return provider.getOntology();
        });
    }
    //endregion

    //region OntologyProvider Implementation
    @Override
    public Optional<IndexProvider> get(String id) {
        return Optional.ofNullable(this.map.get(id));
    }

    @Override
    public Collection<IndexProvider> getAll() {
        return map.values();
    }

    /**
     * checked against {@link IndexProviderRules} and written to the directory first: a provider that is refused or can't
     * be written leaves the registered one in place
     */
    @Override
    public IndexProvider add(IndexProvider indexProvider) {
        IndexProviderRules.validate(indexProvider, BuildVersion.get());
        synchronized (this.versions) {
            directory.store(indexProvider.getOntology(), mapper, indexProvider);
            map.put(indexProvider.getOntology(),indexProvider);
            this.versions.merge(indexProvider.getOntology(), 1L, Long::sum);
        }
        return indexProvider;
    }

    /** how many times the ontology's provider was registered on this engine: 0 for one read at startup (F51.1) */
    @Override
    public long version(String id) {
        synchronized (this.versions) {
            return this.versions.getOrDefault(id, 0L);
        }
    }
    //endregion

    //region Private Methods
    /** a provider as it was posted: its getters also list each nested type at the top level, which a reload would add up */
    private abstract static class AsPosted {
        @JsonIgnore
        abstract List<Entity> getEntities();

        @JsonIgnore
        abstract List<Relation> getRelations();
    }
    //endregion

    //region Fields
    private final ObjectMapper mapper = new ObjectMapper().addMixIn(IndexProvider.class, AsPosted.class);
    private final ProviderDirectory directory;
    private final Map<String, IndexProvider> map = new HashMap<>();
    private final Map<String, Long> versions = new HashMap<>();
    //endregion
}
