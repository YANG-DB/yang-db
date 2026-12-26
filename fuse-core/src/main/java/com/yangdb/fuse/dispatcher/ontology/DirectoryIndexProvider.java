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
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.schema.Entity;
import com.yangdb.fuse.model.schema.IndexProvider;
import com.yangdb.fuse.model.schema.IndexProviderRules;
import com.yangdb.fuse.model.schema.Relation;
import javaslang.collection.Stream;
import org.apache.commons.io.FilenameUtils;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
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
        String currentDir = System.getProperty("user.dir");

        File dir = new File(Paths.get(currentDir, dirName).toString());
        if(!dir.exists()) {
            dir = new File(Thread.currentThread().getContextClassLoader().getResource(dirName).toURI());
        }
        this.dir = dir;
        Stream.of(dir.listFiles() == null ? new File[0] : dir.listFiles())
                // hidden: macOS writes a binary ._x.conf next to each x.conf on some drives, also next to those add() writes
                .filter(file -> FilenameUtils.getExtension(file.getName()).equals("conf") && !file.isHidden())
                .sorted()
                .forEach(file -> {
                    try {
                        // F51.1: a mapping this engine doesn't understand is refused, not read as something else
                        IndexProvider provider = IndexProviderRules.validate(mapper.readValue(file, IndexProvider.class), BuildVersion.get());
                        this.map.put(provider.getOntology(), provider);
                        this.files.put(provider.getOntology(), file);
                    } catch (IOException e) {
                        throw new FuseError.FuseErrorException( "Error reading index provider ",e,new FuseError("Error reading index provider ",file.getName()));
                    }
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
            store(indexProvider);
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
    /** written to a temporary file, then renamed over the ontology's file: startup never reads half a provider */
    private void store(IndexProvider provider) {
        String ontology = provider.getOntology();
        File file = this.files.containsKey(ontology) ? this.files.get(ontology) : newFile(ontology);
        Path temp = Paths.get(file.getPath() + ".tmp");
        try {
            try {
                mapper.writeValue(temp.toFile(), provider);
                Files.move(temp, file.toPath(), StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Failed writing the index provider of ontology [" + ontology + "]", e);
        }
        this.files.put(ontology, file);
    }

    /** the file of an ontology that has none yet; a file of that name that holds another ontology is left alone */
    private File newFile(String ontology) {
        if (ontology == null || ontology.trim().isEmpty() || ontology.startsWith(".") || ontology.matches("(?s).*[/\\\\\\x00].*")) {
            String message = "index provider: \"ontology\" must be a name with no \"/\" or \"\\\" that doesn't start with \".\", not \"" + ontology + "\"";
            throw new FuseError.FuseErrorException(message, new FuseError.Refusal("Index provider error", message));
        }
        File file = new File(this.dir, ontology + "IndexProvider.conf");
        for (int i = 2; this.files.containsValue(file); i++) {
            file = new File(this.dir, ontology + "IndexProvider-" + i + ".conf");
        }
        return file;
    }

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
    private final File dir;
    private final Map<String, IndexProvider> map = new HashMap<>();
    /** the file each ontology's provider was read from or written to */
    private final Map<String, File> files = new HashMap<>();
    private final Map<String, Long> versions = new HashMap<>();
    //endregion
}
