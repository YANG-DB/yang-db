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



import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.schema.IndexProvider;
import com.yangdb.fuse.model.schema.IndexProviderRules;
import javaslang.Tuple2;
import javaslang.collection.Stream;
import org.apache.commons.io.FilenameUtils;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Paths;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Created by roman.margolis on 02/10/2017.
 */
public class DirectoryIndexProvider implements IndexProviderFactory {
    //region Constructors
    public DirectoryIndexProvider(String dirName) throws URISyntaxException {
        this.map = new HashMap<>();
        String currentDir = System.getProperty("user.dir");
        ObjectMapper mapper = new ObjectMapper();

        File dir = new File(Paths.get(currentDir, dirName).toString());
        if(!dir.exists()) {
            dir = new File(Thread.currentThread().getContextClassLoader().getResource(dirName).toURI());
        }
        if (dir.exists()) {
            this.map =
                    Stream.of(dir.listFiles() == null ? new File[0] : dir.listFiles())
                    .filter(file -> FilenameUtils.getExtension(file.getName()).equals("conf"))
                    .map(file -> {
                        try {
                            // F51.1: a mapping this engine doesn't understand is refused, not read as something else
                            return IndexProviderRules.validate(mapper.readValue(file, IndexProvider.class), com.yangdb.fuse.model.BuildVersion.get());
                        } catch (IOException e) {
                            throw new FuseError.FuseErrorException( "Error reading index provider ",e,new FuseError("Error reading index provider ",file.getName()));
                        }
                    }).toJavaMap(provider -> new Tuple2<>(provider.getOntology(), provider));
        }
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

    /** checked against {@link IndexProviderRules} first: a refused provider leaves the registered one in place */
    @Override
    public IndexProvider add(IndexProvider indexProvider) {
        IndexProviderRules.validate(indexProvider, com.yangdb.fuse.model.BuildVersion.get());
        synchronized (this.versions) {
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

    //region Fields
    private Map<String, IndexProvider> map;
    private final Map<String, Long> versions = new HashMap<>();
    //endregion
}
