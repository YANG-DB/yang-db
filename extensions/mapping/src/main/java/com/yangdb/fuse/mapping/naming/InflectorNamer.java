package com.yangdb.fuse.mapping.naming;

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

import com.yangdb.fuse.mapping.spi.Namer;
import org.atteo.evo.inflector.English;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The built-in namer: names from index and field names, in English. Index names become singular entity names
 * ({@code otel_spans} -> {@code Span}, {@code companies} -> {@code Company}). evo-inflector only pluralizes, so a
 * singular is accepted when its plural gives the word back. Field names are split into words (camelCase, snake_case,
 * kebab-case) and lose the suffixes that mark an id ({@code OriginAirportID} -> Origin Airport).
 */
public class InflectorNamer implements Namer {
    private static final Pattern WORD = Pattern.compile("[A-Z]+(?![a-z])|[A-Z]?[a-z]+|\\d+");
    private static final Set<String> ID_WORDS = new HashSet<>(Arrays.asList("id", "ids", "key", "num", "number", "name", "code", "uuid", "ref"));
    /** prefixes of index names that say where the index comes from, not what it holds */
    private static final Pattern INDEX_PREFIX = Pattern.compile(
            "^(opensearch_dashboards_sample_data_|otel-v1-apm-|otel[-_]|logs?[-_]|metrics?[-_]|idx[-_]|ss4o_)");
    /** last words of index names that say what kind of index it is, not what it holds: service_map is a ServiceMap */
    private static final Set<String> GENERIC = new HashSet<>(Arrays.asList("map", "data", "info", "index", "sample", "list", "table",
            "records", "record", "docs", "documents", "store"));
    /** suffixes of rolling indices: dates, numbers, -000001 */
    private static final Pattern INDEX_SUFFIX = Pattern.compile("([-_.]\\d{4}([-_.]\\d{1,2}){0,2}|[-_]\\d+)+$");

    @Override
    public String name() {
        return "inflector";
    }

    @Override
    public int priority() {
        return 0;
    }

    @Override
    public String entityOfIndex(String index) {
        // the rolling suffix first (logs-2026.11.30 -> logs), then the source prefix, unless nothing would be left
        String noSuffix = INDEX_SUFFIX.matcher(index.toLowerCase(Locale.ROOT)).replaceFirst("");
        String noPrefix = INDEX_PREFIX.matcher(noSuffix).replaceFirst("");
        String base = noPrefix.isEmpty() ? noSuffix : noPrefix;
        String[] parts = base.split("[-_.]+");
        String last = parts.length == 0 || parts[parts.length - 1].isEmpty() ? base : parts[parts.length - 1];
        if (parts.length > 1 && GENERIC.contains(last)) return pascal(Arrays.asList(parts[parts.length - 2], singular(last)));
        return pascal(Collections.singletonList(singular(last)));
    }

    @Override
    public String entityOfFields(List<String> fields) {
        List<List<String>> stems = fields.stream().map(InflectorNamer::stem).collect(Collectors.toList());
        List<String> common = commonSuffix(stems);
        List<String> words = common.isEmpty() ? stems.get(0) : common;
        if (words.isEmpty()) words = words(fields.get(0));
        List<String> named = new ArrayList<>(words);
        named.set(named.size() - 1, singular(named.get(named.size() - 1)));
        return pascal(named);
    }

    @Override
    public String relationOfField(String sourceType, String field, String targetType) {
        List<String> s = stem(field);
        List<String> target = words(targetType);
        // the field's role before the target's name: Origin in OriginAirportID, parent in parentSpanId
        List<String> role = s.size() > target.size() && lower(s.subList(s.size() - target.size(), s.size())).equals(lower(target))
                ? s.subList(0, s.size() - target.size()) : Collections.emptyList();
        String logical = com.yangdb.fuse.mapping.rules.Names.logical(field);
        if (role.isEmpty() && logical.contains(".") && !lower(s).equals(lower(target))) {
            // a field of an object: the object says the role (destination.domain -> DestinationService)
            String parent = logical.substring(0, logical.lastIndexOf('.'));
            role = words(parent.contains(".") ? parent.substring(parent.lastIndexOf('.') + 1) : parent);
        }
        List<String> name = new ArrayList<>(role);
        name.addAll(target);
        return pascal(name);
    }

    @Override
    public String propertyOfField(String keyField, String field) {
        List<String> key = stem(keyField);
        List<String> role = key.size() > 1 ? key.subList(0, key.size() - 1) : Collections.emptyList();
        List<String> w = words(field);
        if (!role.isEmpty() && w.size() >= role.size() && lower(w.subList(0, role.size())).equals(lower(role))) {
            w = w.subList(role.size(), w.size());
        }
        return w.isEmpty() ? "name" : camel(w);
    }

    // ---------------------------------------------------------------- words

    /** the words of a field or index name, in order: OriginAirportID -> [Origin, Airport, ID] */
    public static List<String> words(String name) {
        String logical = com.yangdb.fuse.mapping.rules.Names.logical(name);
        String last = logical.contains(".") ? logical.substring(logical.lastIndexOf('.') + 1) : logical;
        List<String> out = new ArrayList<>();
        Matcher m = WORD.matcher(last);
        while (m.find()) out.add(m.group());
        return out;
    }

    /** the words without the trailing ones that mark an id: OriginAirportID -> [Origin, Airport]; serviceName -> [service] */
    public static List<String> stem(String field) {
        List<String> w = new ArrayList<>(words(field));
        while (w.size() > 1 && ID_WORDS.contains(w.get(w.size() - 1).toLowerCase(Locale.ROOT))) {
            w.remove(w.size() - 1);
        }
        return w;
    }

    /** the singular of an English word, when evo-inflector confirms it; else the word */
    public static String singular(String word) {
        String lower = word.toLowerCase(Locale.ROOT);
        List<String> candidates = new ArrayList<>();
        if (lower.endsWith("ies") && lower.length() > 3) candidates.add(word.substring(0, word.length() - 3) + "y");
        if (lower.endsWith("es") && lower.length() > 2) candidates.add(word.substring(0, word.length() - 2));
        // status, address, analysis: an s that isn't a plural's
        if (lower.endsWith("s") && lower.length() > 1 && !lower.endsWith("us") && !lower.endsWith("ss") && !lower.endsWith("is")) {
            candidates.add(word.substring(0, word.length() - 1));
        }
        if (lower.endsWith("ves") && lower.length() > 3) candidates.add(word.substring(0, word.length() - 3) + "f");
        for (String c : candidates) {
            if (English.plural(c).equalsIgnoreCase(word)) return c;
        }
        return word;
    }

    static List<String> commonSuffix(List<List<String>> lists) {
        LinkedList<String> out = new LinkedList<>();
        int min = lists.stream().mapToInt(List::size).min().orElse(0);
        for (int i = 1; i <= min; i++) {
            final int k = i;
            Set<String> at = lists.stream().map(l -> l.get(l.size() - k).toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
            if (at.size() != 1) break;
            out.addFirst(lists.get(0).get(lists.get(0).size() - k));
        }
        return out;
    }

    static String pascal(List<String> words) {
        return words.stream().map(w -> w.isEmpty() ? w : w.substring(0, 1).toUpperCase(Locale.ROOT) +
                (w.equals(w.toUpperCase(Locale.ROOT)) && w.length() > 1 ? w.substring(1).toLowerCase(Locale.ROOT) : w.substring(1)))
                .collect(Collectors.joining());
    }

    static String camel(List<String> words) {
        String p = pascal(words);
        return p.isEmpty() ? p : p.substring(0, 1).toLowerCase(Locale.ROOT) + p.substring(1);
    }

    private static List<String> lower(List<String> words) {
        return words.stream().map(w -> w.toLowerCase(Locale.ROOT)).collect(Collectors.toList());
    }
}
