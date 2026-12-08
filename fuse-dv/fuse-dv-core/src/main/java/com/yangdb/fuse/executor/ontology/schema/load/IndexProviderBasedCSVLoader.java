package com.yangdb.fuse.executor.ontology.schema.load;

/*-
 * #%L
 * fuse-dv-core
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

import com.google.inject.Inject;
import com.yangdb.fuse.dispatcher.driver.IdGeneratorDriver;
import com.yangdb.fuse.executor.ontology.schema.OntologySchemas;
import com.yangdb.fuse.executor.ontology.schema.RawSchema;
import com.yangdb.fuse.model.Range;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.results.LoadResponse;
import org.opensearch.transport.client.Client;

import java.io.*;
import java.nio.file.Files;
import java.util.*;

import static com.yangdb.fuse.executor.ontology.schema.load.DataLoaderUtils.extractFile;
import static com.yangdb.fuse.executor.ontology.schema.load.DataLoaderUtils.getZipType;
import static com.yangdb.fuse.model.results.LoadResponse.LoadResponseImpl;

/**
 * Loader for CSV Data Model to E/S
 * - load with file
 */
public class IndexProviderBasedCSVLoader implements CSVDataLoader {
    private static Map<String, Range.StatefulRange> ranges = new HashMap<>();

    private Client client;
    private CSVTransformer transformer;
    private RawSchema schema;
    private OntologySchemas ontologies;
    private IdGeneratorDriver<Range> idGenerator;
    private LoadSettings loadSettings = LoadSettings.DEFAULTS;

    /** the chunk size, retries and load profile (F10a); the defaults apply when no module binds them */
    @Inject(optional = true)
    public void setLoadSettings(LoadSettings loadSettings) {
        this.loadSettings = loadSettings;
    }

    @Inject
    public IndexProviderBasedCSVLoader(Client client,
                                       CSVTransformer transformer,
                                       RawSchema schema,
                                       OntologySchemas ontologies,
                                       IdGeneratorDriver<Range> idGenerator) {
        this.client = client;
        this.transformer = transformer;
        this.schema = schema;
        this.ontologies = ontologies;
        this.idGenerator = idGenerator;
    }

    public IndexProviderBasedCSVLoader(Client client,
                                       CSVTransformer transformer,
                                       RawSchema schema) {
        this(client, transformer, schema, null, null);
    }

    /**
     * Loads into the named ontology. The assembly ontology uses the injected transformer and schema, as before; any
     * other ontology gets a transformer and raw schema built for it (KNOWN_ISSUES L6).
     */
    @Override
    public LoadResponse<String, FuseError> load(String ontology, String type, String label, File data, GraphDataLoader.Directive directive) throws IOException {
        return forOntology(ontology).load(type, label, data, directive);
    }

    @Override
    public LoadResponse<String, FuseError> load(String ontology, String type, String label, String payload, GraphDataLoader.Directive directive) throws IOException {
        return forOntology(ontology).load(type, label, payload, directive);
    }

    private IndexProviderBasedCSVLoader forOntology(String ontology) {
        if (ontologies == null || ontologies.isAssembly(ontology)) {
            return this;
        }
        RawSchema ontologySchema = ontologies.rawSchema(ontology);
        IndexProviderBasedCSVLoader loader = new IndexProviderBasedCSVLoader(client,
                new CSVTransformer(ontologies.accessor(ontology), ontologies.indexProvider(ontology), ontologySchema, idGenerator, client),
                ontologySchema);
        loader.setLoadSettings(loadSettings);
        return loader;
    }

    @Override
    public LoadResponse<String, FuseError> load(String type, String label, File data, GraphDataLoader.Directive directive) throws IOException {
        DataTransformerContext context;
        String contentType = Files.probeContentType(data.toPath());
        if(Objects.isNull(contentType))
            contentType = getZipType(data);
        if (Arrays.asList("application/gzip", "application/zip").contains(contentType)) {
            List<File> files = Collections.EMPTY_LIST;
            switch (contentType) {
                case "application/gzip":
                    files = extractFile(data);
                    break;
                case "application/zip":
                    files = extractFile(data);
                    break;
            }
            if(!files.isEmpty()) {
                //currently assuming a single entry zip fle
                data = files.get(0);
            }
        }

        context = transformer.transform(readCsv(type, label, new FileReader(data.getAbsoluteFile())), directive);
        return load(context, directive);
    }

    @Override
    public LoadResponse<String, FuseError> load(String type, String label, String payload, GraphDataLoader.Directive directive) throws IOException {
        //todo
        DataTransformerContext context = transformer.transform(new CSVTransformer.CsvElement() {
            @Override
            public String label() {
                return label;
            }

            @Override
            public String type() {
                return type;
            }

            @Override
            public Reader content() {
                return new StringReader(payload);
            }
        }, directive);
        return load(context, directive);
    }

    /**
     * load data into E/S
     *
     * @param context
     * @param directive
     * @return
     */
    private LoadResponse<String, FuseError> load(DataTransformerContext context, GraphDataLoader.Directive directive) {
        //send the rows in chunks, inside the bulk-load profile
        Response upload = LoadUtils.loadChunked(schema, client, context, LoadUtils.opType(directive), loadSettings);
        return new LoadResponseImpl().response(context.getTransformationResponse()).response(upload);
    }

    private CSVTransformer.CsvElement readCsv(String type, String label, Reader reader) {
        return new CSVTransformer.CsvElement() {
            @Override
            public String type() {
                return type;
            }

            @Override
            public String label() {
                return label;
            }

            @Override
            public Reader content() {
                return reader;
            }
        };
    }
}
