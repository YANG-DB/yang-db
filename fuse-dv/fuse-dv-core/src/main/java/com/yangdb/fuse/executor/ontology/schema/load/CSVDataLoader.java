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

import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.results.LoadResponse;

import java.io.File;
import java.io.IOException;

public interface CSVDataLoader {

    /**
     * does:
     *  - unzip file
     *  - split to multiple small files
     *  - for each file (in parallel)
     *      - convert into bulk set
     *      - commit to repository
     */
    LoadResponse<String, FuseError> load(String type, String label, File data, GraphDataLoader.Directive directive) throws IOException;

    /**
     * does:
     *      - given string representation of csv file,
     *      - convert into bulk set
     *      - commit to repository
     */
    LoadResponse<String, FuseError> load(String type, String label, String payload, GraphDataLoader.Directive directive) throws IOException;

    /** loads into the given ontology's indices; the default ignores the ontology (the assembly's) */
    default LoadResponse<String, FuseError> load(String ontology, String type, String label, File data, GraphDataLoader.Directive directive) throws IOException {
        return load(type, label, data, directive);
    }

    /** loads into the given ontology's indices; the default ignores the ontology (the assembly's) */
    default LoadResponse<String, FuseError> load(String ontology, String type, String label, String payload, GraphDataLoader.Directive directive) throws IOException {
        return load(type, label, payload, directive);
    }

}
