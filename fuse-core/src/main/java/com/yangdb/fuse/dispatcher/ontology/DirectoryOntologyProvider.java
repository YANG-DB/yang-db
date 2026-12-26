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


import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.ontology.OntologyFinalizer;
import org.apache.commons.io.FilenameUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URISyntaxException;
import java.util.*;

/**
 * The ontologies of a directory's *.json files, read at startup. {@link #add} writes to the directory, so a restart on
 * the same disk reads the ontology back.
 *
 * Created by roman.margolis on 02/10/2017.
 */
public class DirectoryOntologyProvider implements OntologyProvider {
    private static final Logger logger = LoggerFactory.getLogger(DirectoryOntologyProvider.class);

    //region Constructors
    public DirectoryOntologyProvider(String dirName) throws URISyntaxException {
        this.directory = new ProviderDirectory(dirName, "ontology", ".json");
        this.directory.readAll(file -> {
            if (FilenameUtils.getBaseName(file.getName()).toLowerCase().contains("transformation")) {
                return null;
            }
            JsonNode json = mapper.readTree(file);
            if (!json.isObject()) {
                throw new JsonParseException(null, "not a JSON object");
            }
            // the directory also holds the mapping provider's files, which name no "ont"
            if (!json.hasNonNull("ont")) {
                logger.warn("{} has no \"ont\", so it is not read as an ontology", file.getName());
                return null;
            }
            Ontology ontology = OntologyFinalizer.finalize(mapper.treeToValue(json, Ontology.class));
            this.ontologies.put(ontology.getOnt(), ontology);
            return ontology.getOnt();
        });
    }
    //endregion

    //region OntologyProvider Implementation
    @Override
    public Optional<Ontology> get(String id) {
        return Optional.ofNullable(this.ontologies.get(id));
    }

    @Override
    public Collection<Ontology> getAll() {
        return ontologies.values();
    }

    /** written to the directory first: an ontology that is refused or can't be written leaves the registered one in place */
    @Override
    public synchronized Ontology add(Ontology ontology) {
        OntologyFinalizer.finalize(ontology);
        directory.store(ontology.getOnt(), mapper, ontology);
        ontologies.put(ontology.getOnt(), ontology);
        return ontology;
    }
    //endregion

    //region Fields
    private final ObjectMapper mapper = new ObjectMapper();
    private final ProviderDirectory directory;
    private final Map<String, Ontology> ontologies = new HashMap<>();
    //endregion
}
