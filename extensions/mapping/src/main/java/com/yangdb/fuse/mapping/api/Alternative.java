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

import java.util.ArrayList;
import java.util.List;

/**
 * A decision the rules could not make from the data, left to the user: for example whether {@code Carrier} is an
 * entity or a property of the flight. {@code chosen} is what the draft does now; the options say what each would
 * change.
 */
public class Alternative {
    public String element;
    public String question;
    public String chosen;
    public List<Option> options = new ArrayList<>();
    public Confidence confidence;

    public Alternative() {
    }

    public Alternative(String element, String question, String chosen, Confidence confidence) {
        this.element = element;
        this.question = question;
        this.chosen = chosen;
        this.confidence = confidence;
    }

    public Alternative option(String id, String description) {
        options.add(new Option(id, description));
        return this;
    }

    public static class Option {
        public String id;
        public String description;

        public Option() {
        }

        public Option(String id, String description) {
            this.id = id;
            this.description = description;
        }
    }
}
