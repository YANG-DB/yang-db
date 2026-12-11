package com.yangdb.fuse.model.ontology;

/*-
 * #%L
 * fuse-model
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

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Optional hints for LLM agents and text-to-query prompts, modelled on Apache Ossie's ai_context.
 * Attached to entity types, relationship types and properties of an ontology.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@JsonIgnoreProperties(ignoreUnknown = true)
public class AiContext {
    private String description;
    private List<String> synonyms = new ArrayList<>();
    private String instructions;
    private List<String> exampleQuestions = new ArrayList<>();

    public AiContext() {
    }

    public AiContext(AiContext clone) {
        this.description = clone.description;
        this.synonyms = new ArrayList<>(clone.getSynonyms());
        this.instructions = clone.instructions;
        this.exampleQuestions = new ArrayList<>(clone.getExampleQuestions());
    }

    public static AiContext copy(AiContext source) {
        return source == null ? null : new AiContext(source);
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public List<String> getSynonyms() {
        return synonyms != null ? synonyms : new ArrayList<>();
    }

    public void setSynonyms(List<String> synonyms) {
        this.synonyms = synonyms;
    }

    public String getInstructions() {
        return instructions;
    }

    public void setInstructions(String instructions) {
        this.instructions = instructions;
    }

    public List<String> getExampleQuestions() {
        return exampleQuestions != null ? exampleQuestions : new ArrayList<>();
    }

    public void setExampleQuestions(List<String> exampleQuestions) {
        this.exampleQuestions = exampleQuestions;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        AiContext that = (AiContext) o;
        return Objects.equals(description, that.description)
                && getSynonyms().equals(that.getSynonyms())
                && Objects.equals(instructions, that.instructions)
                && getExampleQuestions().equals(that.getExampleQuestions());
    }

    @Override
    public int hashCode() {
        return Objects.hash(description, getSynonyms(), instructions, getExampleQuestions());
    }
}
