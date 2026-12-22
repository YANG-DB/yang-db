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

import com.yangdb.fuse.model.resourceInfo.FuseError;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;

/**
 * Rules every engine applies to an index provider when it is registered or loaded, so that a mapping this engine does
 * not understand is refused instead of read as something else (ROADMAP F51.1):
 * <ul>
 *   <li>the {@code mapping} kind of each entity and relation is one the engine knows;</li>
 *   <li>a {@code Filter} entity names its base ({@code of}) and a {@code query} on the allow-list
 *       ({@link FilterQuery}), and nothing that is the base's ({@code props}, {@code partition}, {@code idField},
 *       {@code fields}, {@code nested});</li>
 *   <li>{@code query} and {@code of} appear on {@code Filter} entities only; {@code idTemplate} is reserved (F51.2) and
 *       refused everywhere;</li>
 *   <li>{@code minEngineVersion}: an engine older than it refuses the provider. A provider that uses a kind newer than
 *       0.12 gets the version that kind needs, so engines from now on can refuse what they don't know.</li>
 * </ul>
 */
public final class IndexProviderRules {
    public static final String FILTER = "filter";
    public static final String OF = "of";
    public static final String QUERY = "query";
    public static final String ID_TEMPLATE = "idTemplate";
    public static final String MIN_ENGINE_VERSION = "minEngineVersion";
    /** the first engine version that knows the {@code Filter} kind */
    public static final String FILTER_SINCE = "0.19.0";

    private static final Set<String> ENTITY_KINDS = new HashSet<>(Arrays.asList(
            "index", "child", "embedded", "nested", "event", "derived", FILTER));
    private static final Set<String> RELATION_KINDS = new HashSet<>(Arrays.asList(
            "index", "child", "embedded", "nested", "field"));
    /** what a Filter entity takes from its base and must not repeat */
    private static final List<String> BASE_KEYS = Arrays.asList("idField", "fields");

    private IndexProviderRules() {
    }

    public static boolean isFilter(Entity entity) {
        return FILTER.equalsIgnoreCase(entity.getMapping());
    }

    /** the base entity type of a Filter entity */
    public static String of(Entity entity) {
        Object of = entity.getAdditionalProperties() == null ? null : entity.getAdditionalProperties().get(OF);
        return of == null ? null : of.toString();
    }

    /** the raw query object of a Filter entity (a map, as Jackson read it) */
    public static Object query(Entity entity) {
        return entity.getAdditionalProperties() == null ? null : entity.getAdditionalProperties().get(QUERY);
    }

    /**
     * checks the provider against the rules above, and records the engine version it needs
     *
     * @param engineVersion this engine's version ({@link #engineVersion()}); "unknown" skips the version check
     * @throws FuseError.FuseErrorException a {@link FuseError.Refusal} (400) naming the rule
     */
    public static IndexProvider validate(IndexProvider provider, String engineVersion) {
        try {
            check(provider);
        } catch (IllegalArgumentException e) {
            throw refusal("index provider " + provider.getOntology() + ": " + e.getMessage());
        }
        String needed = neededVersion(provider);
        Object declared = provider.getAdditionalProperties().get(MIN_ENGINE_VERSION);
        if (declared != null && compare(declared.toString(), needed) < 0) {
            throw refusal("index provider " + provider.getOntology() + ": " + MIN_ENGINE_VERSION + " " + declared
                    + " is older than the " + needed + " its Filter entities need");
        }
        String minimum = declared == null ? needed : declared.toString();
        if (minimum != null && isKnown(engineVersion) && compare(engineVersion, minimum) < 0) {
            throw refusal("index provider " + provider.getOntology() + " needs engine " + minimum + " or later; this engine is "
                    + engineVersion + ". Upgrade every engine node before registering it");
        }
        if (declared == null && needed != null) {
            provider.setAdditionalProperty(MIN_ENGINE_VERSION, needed);
        }
        return provider;
    }

    /** the version of this engine, from the build ("unknown" in an IDE build) */
    public static String engineVersion() {
        try (InputStream in = IndexProviderRules.class.getResourceAsStream("/yangdb-version.properties")) {
            if (in == null) {
                return "unknown";
            }
            Properties props = new Properties();
            props.load(in);
            String version = props.getProperty("version", "").trim();
            return version.isEmpty() || version.contains("${") ? "unknown" : version;
        } catch (IOException e) {
            return "unknown";
        }
    }

    private static String neededVersion(IndexProvider provider) {
        return provider.getEntities().stream().anyMatch(IndexProviderRules::isFilter) ? FILTER_SINCE : null;
    }

    private static void check(IndexProvider provider) {
        if (provider.getAdditionalProperties().containsKey(ID_TEMPLATE)) {
            throw new IllegalArgumentException("\"" + ID_TEMPLATE + "\" is reserved for a later release and not supported");
        }
        for (Entity entity : provider.getEntities()) {
            checkEntity(provider, entity);
            for (Entity nested : entity.getNested() == null ? Collections.<Entity>emptyList() : entity.getNested()) {
                checkEntity(provider, nested);
            }
        }
        for (Relation relation : provider.getRelations()) {
            checkRelation(relation);
            for (Relation nested : relation.getNested() == null ? Collections.<Relation>emptyList() : relation.getNested()) {
                checkRelation(nested);
            }
        }
    }

    private static void checkEntity(IndexProvider provider, Entity entity) {
        String owner = "entity " + entity.getType();
        checkKind(owner, entity.getMapping(), ENTITY_KINDS);
        Map<String, Object> extra = entity.getAdditionalProperties() == null ? Collections.emptyMap() : entity.getAdditionalProperties();
        if (extra.containsKey(ID_TEMPLATE)) {
            throw new IllegalArgumentException(owner + ": \"" + ID_TEMPLATE + "\" is reserved for a later release and not supported");
        }
        if (!isFilter(entity)) {
            for (String key : Arrays.asList(QUERY, OF)) {
                if (extra.containsKey(key)) {
                    throw new IllegalArgumentException(owner + ": \"" + key + "\" is only allowed on a \"mapping\": \"Filter\" entity");
                }
            }
            return;
        }
        // a Filter entity: everything about its documents is the base's
        if (entity.getProps() != null || entity.getPartition() != null) {
            throw new IllegalArgumentException(owner + ": a Filter entity has no \"props\" or \"partition\": its indices are its base's");
        }
        for (String key : BASE_KEYS) {
            if (extra.containsKey(key)) {
                throw new IllegalArgumentException(owner + ": a Filter entity has no \"" + key + "\": it is its base's");
            }
        }
        if (entity.getNested() != null && !entity.getNested().isEmpty()) {
            throw new IllegalArgumentException(owner + ": a Filter entity has no nested entities");
        }
        String of = of(entity);
        if (of == null || of.isEmpty()) {
            throw new IllegalArgumentException(owner + ": a Filter entity needs \"of\": the entity whose documents it filters");
        }
        Entity base = provider.getEntities().stream().filter(e -> of.equals(e.getType())).findFirst().orElseThrow(() ->
                new IllegalArgumentException(owner + ": its base \"" + of + "\" is not an entity of this index provider"));
        if (isFilter(base)) {
            throw new IllegalArgumentException(owner + ": its base " + of + " is a Filter entity; AND the two queries into one instead");
        }
        if ("derived".equalsIgnoreCase(base.getMapping())) {
            throw new IllegalArgumentException(owner + ": its base " + of + " is a Derived entity, which has no documents to filter");
        }
        if (base.getPartition() != null && "nested".equalsIgnoreCase(base.getPartition())) {
            throw new IllegalArgumentException(owner + ": its base " + of + " is nested in another entity's documents");
        }
        Object query = query(entity);
        if (query == null) {
            throw new IllegalArgumentException(owner + ": a Filter entity needs \"query\": the OpenSearch query its documents match");
        }
        try {
            FilterQuery.fields(query);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(owner + ": " + e.getMessage());
        }
    }

    private static void checkRelation(Relation relation) {
        String owner = "relation " + relation.getType();
        if (FILTER.equalsIgnoreCase(relation.getMapping())) {
            throw new IllegalArgumentException(owner + ": relationships defined by a query are not supported yet");
        }
        checkKind(owner, relation.getMapping(), RELATION_KINDS);
        Map<String, Object> extra = relation.getAdditionalProperties() == null ? Collections.emptyMap() : relation.getAdditionalProperties();
        for (String key : Arrays.asList(QUERY, OF, ID_TEMPLATE)) {
            if (extra.containsKey(key)) {
                throw new IllegalArgumentException(owner + ": \"" + key + "\" is not supported on a relationship");
            }
        }
    }

    private static void checkKind(String owner, String mapping, Set<String> known) {
        if (mapping != null && !mapping.isEmpty() && !known.contains(mapping.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException(owner + ": unknown \"mapping\": \"" + mapping + "\"; this engine knows "
                    + new TreeSet<>(known));
        }
    }

    private static boolean isKnown(String version) {
        return version != null && !version.isEmpty() && Character.isDigit(version.charAt(0));
    }

    /** numeric comparison of the dotted prefix: 0.19.0-SNAPSHOT counts as 0.19.0 */
    static int compare(String a, String b) {
        if (b == null) {
            return 1;
        }
        int[] x = numbers(a);
        int[] y = numbers(b);
        for (int i = 0; i < 3; i++) {
            if (x[i] != y[i]) {
                return Integer.compare(x[i], y[i]);
            }
        }
        return 0;
    }

    private static int[] numbers(String version) {
        int[] parts = new int[3];
        String[] split = version.split("[^0-9]+", -1);
        int at = 0;
        for (String s : split) {
            if (at == 3) {
                break;
            }
            if (s.isEmpty()) {
                if (at > 0) {
                    break;
                }
                continue;
            }
            parts[at++] = Integer.parseInt(s.length() > 9 ? s.substring(0, 9) : s);
        }
        return parts;
    }

    private static FuseError.FuseErrorException refusal(String message) {
        return new FuseError.FuseErrorException(message, new FuseError.Refusal("Index provider error", message));
    }
}
