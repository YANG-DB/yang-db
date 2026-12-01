package com.yangdb.fuse.mapping.core;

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

import com.yangdb.fuse.mapping.api.*;
import com.yangdb.fuse.mapping.spi.CheckContext;
import com.yangdb.fuse.mapping.spi.EvidenceSource;
import com.yangdb.fuse.mapping.spi.MappingCheck;
import com.yangdb.fuse.mapping.spi.Recommender;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.schema.IndexProvider;
import com.yangdb.fuse.mapping.spi.Phase;
import com.yangdb.fuse.mapping.spi.SuggestionContext;
import com.yangdb.fuse.mapping.spi.SuggestionRule;

import java.util.List;
import java.util.Locale;

/** Runs the installed rules, phase by phase, over the request's indices, and writes the draft. */
public class DefaultMappingAssistant implements MappingAssistant {
    private final MappingPlugins plugins;
    private final EvidenceSource evidence;

    public DefaultMappingAssistant(MappingPlugins plugins, EvidenceSource evidence) {
        this.plugins = plugins;
        this.evidence = evidence;
    }

    @Override
    public Suggestion suggest(SuggestRequest request) {
        if (request == null || request.indices == null || request.indices.isEmpty()) {
            throw new IllegalArgumentException("no indices: give the names or patterns of the indices to map");
        }
        SuggestSettings settings = request.settings != null ? request.settings : new SuggestSettings();
        List<String> indices = evidence.resolve(request.indices);
        if (indices.isEmpty()) {
            throw new IllegalArgumentException("no index matches " + request.indices);
        }
        SuggestionContext ctx = new SuggestionContext(settings, evidence, plugins.namer());
        ctx.draft().indices.addAll(indices);
        ctx.choices(request.choices);
        ctx.renames(request.renames);
        for (Phase phase : Phase.values()) {
            for (SuggestionRule rule : plugins.rules(phase)) {
                ctx.currentRule(rule.name());
                rule.apply(ctx);
            }
        }
        String name = request.ontology != null && !request.ontology.isEmpty() ? request.ontology : defaultName(ctx, indices);
        Suggestion s = new Suggestion();
        s.indices.addAll(indices);
        DraftWriter writer = new DraftWriter();
        s.ontology = writer.ontology(name, ctx.draft(), ctx.notes());
        s.indexProvider = writer.indexProvider(name, ctx.draft());
        s.evidence.addAll(ctx.records());
        s.alternatives.addAll(ctx.alternatives());
        s.notes.addAll(ctx.notes());
        return s;
    }

    @Override
    public ValidationReport validate(Ontology ontology, IndexProvider indexProvider, SuggestSettings settings) {
        if (ontology == null || indexProvider == null) {
            throw new IllegalArgumentException("give an ontology and an index provider, or the name of a registered pair");
        }
        ValidationReport report = new ValidationReport();
        report.ontology = ontology.getOnt();
        report.ok = true;
        CheckContext ctx = new CheckContext(ontology, indexProvider, evidence, settings != null ? settings : new SuggestSettings());
        for (MappingCheck check : plugins.checks()) {
            report.checks.add(check.name());
            ctx.currentCheck(check.name());
            try {
                check.check(ctx).forEach(report::add);
            } catch (RuntimeException e) {
                // a check that fails says so; the others still run
                report.add(ctx.finding(MappingCheck.CheckResult.Severity.ERROR, "ontology",
                        "the check " + check.name() + " failed: " + e.getClass().getSimpleName() + ": " + e.getMessage()));
            }
        }
        for (Recommender recommender : plugins.recommenders()) {
            report.recommenders.add(recommender.name());
            ctx.currentCheck(recommender.name());
            try {
                for (Recommender.Recommendation r : recommender.recommend(ctx)) {
                    if (r.recommender == null) r.recommender = recommender.name();
                    report.recommendations.add(r);
                }
            } catch (RuntimeException e) {
                // advice is optional: a recommender that fails says so as info, and stops nothing
                report.add(ctx.finding(MappingCheck.CheckResult.Severity.INFO, "ontology",
                        "the recommender " + recommender.name() + " failed: " + e.getClass().getSimpleName() + ": " + e.getMessage()));
            }
        }
        return report;
    }

    @Override
    public List<PluginInfo> plugins() {
        return plugins.describe();
    }

    /** the first entity's name, as a graph: Span -> SpanGraph */
    private String defaultName(SuggestionContext ctx, List<String> indices) {
        String first = ctx.draft().entities.isEmpty() ? plugins.namer().entityOfIndex(indices.get(0)) : ctx.draft().entities.get(0).type;
        return first.substring(0, 1).toUpperCase(Locale.ROOT) + first.substring(1) + "Graph";
    }
}
