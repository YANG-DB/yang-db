package com.yangdb.fuse.model.schema;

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

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The {@code materialized} block of an {@code Event} entity (ROADMAP F51.3): how the engine builds the entity's index from
 * the documents of another one, one entity per distinct key (docs/revival/F51_3_MATERIALIZED_ENTITIES.md). Queries don't
 * read it: to them the entity is an {@code Event} entity like any other. {@link #of} is the only way to get one, so a
 * definition always follows the rules below.
 */
public final class MaterializedDefinition {
    public static final String MATERIALIZED = "materialized";

    public enum Function {count, sum, avg, min, max}

    /** a source field that is part of the key; {@code interval} is set for a date: fixed windows of that length, in UTC */
    public static final class Key {
        private Key(String field, String name, String interval) {
            this.field = field;
            this.name = name;
            this.interval = interval;
        }

        public final String field;
        public final String name;
        public final String interval;
    }

    /** a value computed over the documents that share the key; {@code field} is null for {@code count} */
    public static final class Value {
        private Value(String name, Function function, String field) {
            this.name = name;
            this.function = function;
            this.field = field;
        }

        public final String name;
        public final Function function;
        public final String field;
    }

    private static final Pattern INDEX = Pattern.compile("[a-z0-9][a-z0-9_.-]*");
    private static final Pattern NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_]*");
    private static final Pattern INTERVAL = Pattern.compile("[1-9][0-9]*(ms|s|m|h|d)");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}]*)}");
    /** a character that a whole number can't contain either */
    private static final Pattern SEPARATOR = Pattern.compile("[^\\p{L}\\p{N}.{}\\s-]");

    /**
     * @return the entity's definition, or empty when it has none
     * @throws IllegalArgumentException naming the rule the block breaks
     */
    public static Optional<MaterializedDefinition> of(Entity entity) {
        Object block = entity.getAdditionalProperties().get(MATERIALIZED);
        if (block == null) {
            return Optional.empty();
        }
        return Optional.of(new MaterializedDefinition(entity, object(block, MATERIALIZED, "source", "index", "query", "key", "idTemplate", "values")));
    }

    private MaterializedDefinition(Entity entity, Map<String, Object> block) {
        check("event".equalsIgnoreCase(entity.getMapping()) && "static".equalsIgnoreCase(entity.getPartition()),
                "needs \"mapping\": \"Event\" and \"partition\": \"static\"");
        check(!entity.getAdditionalProperties().containsKey("fields"), "takes no \"fields\": name the properties in \"key\" and \"values\"");
        List<String> names = entity.getProps() == null ? null : entity.getProps().getValues();
        check(names != null && names.size() == 1 && matches(INDEX, names.get(0)), "needs exactly one index name or alias in \"props\"");
        this.entity = entity.getType();
        this.readAs = names.get(0);
        this.idField = string(entity.getAdditionalProperties(), "idField", "the entity");
        check(matches(NAME, idField), "\"idField\" must be a name of letters, digits and _, not \"" + idField + "\"");
        this.source = string(block, "source", MATERIALIZED);
        this.index = block.containsKey("index") ? string(block, "index", MATERIALIZED) : readAs;
        check(matches(INDEX, source) && matches(INDEX, index), "\"source\" and \"index\" are each the name of one index, without wildcards");
        check(!source.equals(index) && !source.equals(readAs), "\"source\" can't be the entity's own index");
        this.block = block;
        this.query = block.get("query");
        if (query != null) {
            FilterQuery.fields(query);
        }

        Set<String> used = new HashSet<>();
        for (Object item : list(block, "key")) {
            Map<String, Object> key = object(item, "key", "field", "name", "interval");
            String interval = key.containsKey("interval") ? string(key, "interval", "key") : null;
            check(interval == null || matches(INTERVAL, interval), "\"interval\" is a fixed length such as 6h or 1d, not \"" + interval + "\"");
            keys.add(new Key(field(key), name(key, used), interval));
        }
        check(!keys.isEmpty(), "needs at least one \"key\"");
        for (Object item : list(block, "values")) {
            Map<String, Object> value = object(item, "values", "name", "function", "field");
            String function = string(value, "function", "values");
            check(Arrays.stream(Function.values()).anyMatch(f -> f.name().equals(function)),
                    "unknown function \"" + function + "\"; one of " + Arrays.toString(Function.values()));
            boolean count = Function.count.name().equals(function);
            check(!count || !value.containsKey("field"), "\"count\" counts documents and takes no \"field\"");
            values.add(new Value(name(value, used), Function.valueOf(function), count ? null : field(value)));
        }

        if (block.containsKey("idTemplate")) {
            check(!used.contains(idField), "with an \"idTemplate\", \"idField\" is a field of its own, not \"" + idField + "\"");
            readTemplate(string(block, "idTemplate", MATERIALIZED));
        } else {
            check(keys.size() == 1 && keys.get(0).name.equals(idField),
                    "without an \"idTemplate\" there is one \"key\", named as the \"idField\"");
        }
    }

    /** text and every key once, two neighbours always apart by the same character */
    private void readTemplate(String template) {
        List<String> placed = new ArrayList<>();
        Matcher placeholder = PLACEHOLDER.matcher(template);
        int end = 0;
        while (placeholder.find()) {
            String between = template.substring(end, placeholder.start());
            if (!placed.isEmpty()) {
                check(matches(SEPARATOR, between) && (separator == null || separator.equals(between)),
                        "\"idTemplate\" needs the same single character between any two keys, not a letter, digit, space, '-' or '.'");
                separator = between;
            }
            template(between);
            placed.add(placeholder.group(1));
            idParts.add(new String[]{null, placeholder.group(1)});
            end = placeholder.end();
        }
        template(template.substring(end));
        List<String> names = new ArrayList<>();
        keys.forEach(key -> names.add(key.name));
        check(placed.size() == names.size() && new HashSet<>(placed).equals(new HashSet<>(names)),
                "\"idTemplate\" must name every key once: " + names);
    }

    private void template(String text) {
        check(text.indexOf('{') < 0 && text.indexOf('}') < 0, "\"idTemplate\" has a brace without its pair");
        if (!text.isEmpty()) {
            idParts.add(new String[]{text, null});
        }
    }

    //region Reading the block
    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(Object value, String owner, String... allowed) {
        check(value instanceof Map, "\"" + owner + "\" holds objects");
        Map<String, Object> map = (Map<String, Object>) value;
        for (String key : map.keySet()) {
            check(Arrays.asList(allowed).contains(key), "unknown \"" + key + "\" in \"" + owner + "\"; it takes " + Arrays.toString(allowed));
        }
        return map;
    }

    private static List<?> list(Map<String, Object> block, String name) {
        Object value = block.getOrDefault(name, Collections.emptyList());
        check(value instanceof List, "\"" + name + "\" must be a list");
        return (List<?>) value;
    }

    private static String string(Map<String, Object> map, String name, String owner) {
        Object value = map.get(name);
        check(value instanceof String && !((String) value).isEmpty(), "\"" + owner + "\" needs \"" + name + "\"");
        return (String) value;
    }

    private static String field(Map<String, Object> map) {
        String field = string(map, "field", "key and values");
        check(!field.contains("*"), "\"field\" is one field, not \"" + field + "\"");
        return field;
    }

    private static String name(Map<String, Object> map, Set<String> used) {
        String name = string(map, "name", "key and values");
        check(matches(NAME, name), "\"name\" is made of letters, digits and _, not \"" + name + "\"");
        check(used.add(name), "two keys or values are named \"" + name + "\"");
        return name;
    }

    private static boolean matches(Pattern pattern, String value) {
        return value != null && pattern.matcher(value).matches();
    }

    private static void check(boolean ok, String rule) {
        if (!ok) {
            throw new IllegalArgumentException(MATERIALIZED + ": " + rule);
        }
    }
    //endregion

    //region Properties
    /** the entity type */
    public String getEntity() {
        return entity;
    }

    /** the name queries read: the index, or an alias of it */
    public String getReadAs() {
        return readAs;
    }

    /** the index the engine builds */
    public String getIndex() {
        return index;
    }

    public String getSource() {
        return source;
    }

    public String getIdField() {
        return idField;
    }

    /** the block as it was written */
    public Map<String, Object> getBlock() {
        return block;
    }

    /** which source documents take part ({@link FilterQuery}), or null: all */
    public Object getQuery() {
        return query;
    }

    public List<Key> getKeys() {
        return keys;
    }

    public List<Value> getValues() {
        return values;
    }

    /** the id in pieces, each {@code {text, null}} or {@code {null, name of a key}}; empty when the one key is the id */
    public List<String[]> getIdParts() {
        return idParts;
    }

    /** the character between two keys in the id, which no text key may contain; null when the id has one key */
    public String getSeparator() {
        return separator;
    }
    //endregion

    private final String entity;
    private final String readAs;
    private final String index;
    private final String source;
    private final String idField;
    private final Map<String, Object> block;
    private final Object query;
    private final List<Key> keys = new ArrayList<>();
    private final List<Value> values = new ArrayList<>();
    private final List<String[]> idParts = new ArrayList<>();
    private String separator;
}
