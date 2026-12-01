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

import com.yangdb.fuse.mapping.spi.MappingCheck.CheckResult;
import com.yangdb.fuse.mapping.spi.Recommender.Recommendation;

import java.util.ArrayList;
import java.util.List;

/**
 * The answer of {@code POST /fuse/mapping/validate}: every check's findings. {@code ok} is true when there is no
 * error; warnings and info don't stop a registration. {@code recommendations} is the recommenders' advice (F32.3).
 */
public class ValidationReport {
    public String specVersion = "1";
    public String ontology;
    public boolean ok;
    public int errors;
    public int warnings;
    public int infos;
    /** the checks that ran, in order */
    public List<String> checks = new ArrayList<>();
    public List<CheckResult> findings = new ArrayList<>();
    /** the recommenders that ran, in order */
    public List<String> recommenders = new ArrayList<>();
    public List<Recommendation> recommendations = new ArrayList<>();

    public ValidationReport() {
    }

    public ValidationReport add(CheckResult r) {
        findings.add(r);
        switch (r.severity) {
            case ERROR: errors++; break;
            case WARNING: warnings++; break;
            default: infos++;
        }
        ok = errors == 0;
        return this;
    }
}
