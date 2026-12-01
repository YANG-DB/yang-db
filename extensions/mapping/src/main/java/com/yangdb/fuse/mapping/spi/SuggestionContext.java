package com.yangdb.fuse.mapping.spi;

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

import com.yangdb.fuse.mapping.api.Alternative;
import com.yangdb.fuse.mapping.api.Confidence;
import com.yangdb.fuse.mapping.api.ElementEvidence;
import com.yangdb.fuse.mapping.api.SuggestSettings;
import com.yangdb.fuse.mapping.draft.Draft;

import java.util.*;

/**
 * What a rule works with: the request's settings, the data (through a caching view of the evidence source), the
 * draft, the namer, and where to record evidence, alternatives and notes.
 */
public class SuggestionContext {
    private final SuggestSettings settings;
    private final EvidenceSource evidence;
    private final Namer namer;
    private final Draft draft = new Draft();
    private final List<ElementEvidence> records = new ArrayList<>();
    private final List<Alternative> alternatives = new ArrayList<>();
    private final List<String> notes = new ArrayList<>();
    private final Map<String, Map<String, FieldInfo>> fields = new HashMap<>();
    private final Map<String, Long> counts = new HashMap<>();
    private final Map<String, Map<String, FieldStats>> stats = new HashMap<>();
    private String rule = "";
    private Map<String, String> choices = Collections.emptyMap();
    private Map<String, String> renames = Collections.emptyMap();

    public SuggestionContext(SuggestSettings settings, EvidenceSource evidence, Namer namer) {
        this.settings = settings;
        this.evidence = evidence;
        this.namer = namer;
    }

    /** the request's answers to alternatives (element -> option id) */
    public Map<String, String> choices() {
        return choices;
    }

    /** the user's choice for an element, or null */
    public String choice(String element) {
        return choices.get(element);
    }

    public void choices(Map<String, String> choices) {
        this.choices = choices != null ? choices : Collections.<String, String>emptyMap();
    }

    /** the request's renames: Type -> name, Type.property -> name */
    public Map<String, String> renames() {
        return renames;
    }

    public void renames(Map<String, String> renames) {
        this.renames = renames != null ? renames : Collections.<String, String>emptyMap();
    }

    public SuggestSettings settings() {
        return settings;
    }

    public EvidenceSource evidence() {
        return evidence;
    }

    public Namer namer() {
        return namer;
    }

    public Draft draft() {
        return draft;
    }

    /** the index's fields (cached) */
    public Map<String, FieldInfo> fields(String index) {
        return fields.computeIfAbsent(index, evidence::fields);
    }

    /** the index's document count (cached) */
    public long count(String index) {
        return counts.computeIfAbsent(index, evidence::count);
    }

    /** distinct values and presence of every aggregatable field of the index (cached) */
    public Map<String, FieldStats> stats(String index) {
        return stats.computeIfAbsent(index, i -> {
            List<String> aggregatable = new ArrayList<>();
            fields(i).values().forEach(f -> { if (f.isAggregatable()) aggregatable.add(f.path); });
            return aggregatable.isEmpty() || count(i) == 0 ? Collections.emptyMap() : evidence.stats(i, aggregatable);
        });
    }

    /** record why an element is in the draft; the rule's name is added */
    public ElementEvidence evidence(String element, Confidence confidence, String reason, Map<String, Object> facts) {
        records.removeIf(r -> r.element.equals(element));
        ElementEvidence e = new ElementEvidence(element, confidence, reason, rule, facts);
        records.add(e);
        return e;
    }

    /** move the evidence of an element to a new name (a rename) */
    public void renameEvidence(String from, String to) {
        records.forEach(r -> { if (r.element.equals(from)) r.element = to; });
        alternatives.forEach(a -> { if (a.element.equals(from)) a.element = to; });
    }

    /** renames the first record of an element only: several relationships made under one name, renamed apart */
    public void renameOneEvidence(String from, String to) {
        records.stream().filter(r -> r.element.equals(from)).findFirst().ifPresent(r -> r.element = to);
    }

    /** renames every element that starts with {@code from} ({@code property:Span.} to {@code property:Operation.}) */
    public void renameEvidencePrefix(String from, String to) {
        records.forEach(r -> { if (r.element.startsWith(from)) r.element = to + r.element.substring(from.length()); });
        alternatives.forEach(a -> { if (a.element.startsWith(from)) a.element = to + a.element.substring(from.length()); });
    }

    public Alternative alternative(Alternative alternative) {
        alternatives.add(alternative);
        return alternative;
    }

    public void note(String note) {
        notes.add(note);
    }

    public List<ElementEvidence> records() {
        return records;
    }

    public List<Alternative> alternatives() {
        return alternatives;
    }

    public List<String> notes() {
        return notes;
    }

    /** set by the engine before each rule runs */
    public void currentRule(String rule) {
        this.rule = rule;
    }
}
