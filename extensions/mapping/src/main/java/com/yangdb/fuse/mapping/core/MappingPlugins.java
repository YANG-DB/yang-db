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

import com.yangdb.fuse.mapping.api.PluginInfo;
import com.yangdb.fuse.mapping.naming.InflectorNamer;
import com.yangdb.fuse.mapping.spi.*;

import java.util.*;
import java.util.stream.Collectors;

/**
 * The mapping assistant's plugins, found with {@link ServiceLoader}: suggestion rules, namers, checks and
 * recommenders. The built-in ones are listed in this module's {@code META-INF/services} like any other, so a plugin
 * jar works the same way. A plugin rule with the name of a built-in rule replaces it.
 */
public class MappingPlugins {
    /** the packages of the built-in rules and namer */
    private static final List<String> BUILT_IN = Arrays.asList("com.yangdb.fuse.mapping.rules.", "com.yangdb.fuse.mapping.naming.",
            "com.yangdb.fuse.mapping.checks.", "com.yangdb.fuse.mapping.recommend.");
    private static volatile MappingPlugins installed;

    private final List<SuggestionRule> rules;
    private final Namer namer;
    private final List<Namer> namers;
    private final List<MappingCheck> checks;
    private final List<Recommender> recommenders;

    public MappingPlugins(List<SuggestionRule> rules, List<Namer> namers, List<MappingCheck> checks, List<Recommender> recommenders) {
        Map<String, SuggestionRule> byName = new LinkedHashMap<>();
        for (SuggestionRule r : rules) {
            SuggestionRule other = byName.get(r.name());
            if (other == null || isBuiltIn(other) && !isBuiltIn(r)) byName.put(r.name(), r);
        }
        this.rules = byName.values().stream()
                .sorted(Comparator.comparing(SuggestionRule::phase).thenComparingInt(SuggestionRule::order).thenComparing(SuggestionRule::name))
                .collect(Collectors.toList());
        this.namers = namers.stream().sorted(Comparator.comparingInt(Namer::priority).reversed()).collect(Collectors.toList());
        Namer builtIn = namers.stream().filter(n -> n instanceof InflectorNamer).findFirst().orElseGet(InflectorNamer::new);
        this.namer = this.namers.isEmpty() ? builtIn : new FallbackNamer(this.namers.get(0), builtIn);
        Map<String, MappingCheck> checksByName = new TreeMap<>();
        for (MappingCheck c : checks) {
            MappingCheck other = checksByName.get(c.name());
            if (other == null || isBuiltIn(other) && !isBuiltIn(c)) checksByName.put(c.name(), c);
        }
        this.checks = new ArrayList<>(checksByName.values());
        Map<String, Recommender> recommendersByName = new TreeMap<>();
        for (Recommender r : recommenders) {
            Recommender other = recommendersByName.get(r.name());
            if (other == null || isBuiltIn(other) && !isBuiltIn(r)) recommendersByName.put(r.name(), r);
        }
        this.recommenders = new ArrayList<>(recommendersByName.values());
    }

    /** the plugins on the class path (loaded once) */
    public static MappingPlugins installed() {
        if (installed == null) {
            synchronized (MappingPlugins.class) {
                if (installed == null) installed = load(MappingPlugins.class.getClassLoader());
            }
        }
        return installed;
    }

    public static MappingPlugins load(ClassLoader loader) {
        return new MappingPlugins(all(SuggestionRule.class, loader), all(Namer.class, loader),
                all(MappingCheck.class, loader), all(Recommender.class, loader));
    }

    private static <T> List<T> all(Class<T> type, ClassLoader loader) {
        List<T> out = new ArrayList<>();
        ServiceLoader.load(type, loader).forEach(out::add);
        return out;
    }

    private static boolean isBuiltIn(Object plugin) {
        return BUILT_IN.stream().anyMatch(plugin.getClass().getName()::startsWith);
    }

    public List<SuggestionRule> rules() {
        return rules;
    }

    public List<SuggestionRule> rules(Phase phase) {
        return rules.stream().filter(r -> r.phase() == phase).collect(Collectors.toList());
    }

    public Namer namer() {
        return namer;
    }

    public List<MappingCheck> checks() {
        return checks;
    }

    public List<Recommender> recommenders() {
        return recommenders;
    }

    public List<PluginInfo> describe() {
        List<PluginInfo> out = new ArrayList<>();
        rules.forEach(r -> out.add(new PluginInfo("rule", r.name(), r.description(), r.phase().name(), r.order(), r.getClass().getName())));
        namers.forEach(n -> out.add(new PluginInfo("namer", n.name(), "", null, n.priority(), n.getClass().getName())));
        checks.forEach(c -> out.add(new PluginInfo("check", c.name(), c.description(), null, 0, c.getClass().getName())));
        recommenders.forEach(r -> out.add(new PluginInfo("recommender", r.name(), r.description(), null, 0, r.getClass().getName())));
        return out;
    }

    /** the chosen namer, with the built-in one answering where it returns null */
    static final class FallbackNamer implements Namer {
        private final Namer first;
        private final Namer fallback;

        FallbackNamer(Namer first, Namer fallback) {
            this.first = first;
            this.fallback = fallback;
        }

        @Override
        public String name() {
            return first.name();
        }

        @Override
        public int priority() {
            return first.priority();
        }

        @Override
        public String entityOfIndex(String index) {
            return or(first.entityOfIndex(index), () -> fallback.entityOfIndex(index));
        }

        @Override
        public String entityOfFields(List<String> fields) {
            return or(first.entityOfFields(fields), () -> fallback.entityOfFields(fields));
        }

        @Override
        public String relationOfField(String sourceType, String field, String targetType) {
            return or(first.relationOfField(sourceType, field, targetType), () -> fallback.relationOfField(sourceType, field, targetType));
        }

        @Override
        public String propertyOfField(String keyField, String field) {
            return or(first.propertyOfField(keyField, field), () -> fallback.propertyOfField(keyField, field));
        }

        private static String or(String value, java.util.function.Supplier<String> otherwise) {
            return value != null && !value.isEmpty() ? value : otherwise.get();
        }
    }
}
