package com.yangdb.fuse.executor.materialized;

/*-
 * #%L
 * fuse-dv-core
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

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.inject.Inject;
import com.google.inject.name.Named;
import com.yangdb.fuse.dispatcher.ontology.IndexProviderFactory;
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.executor.ExecutorModule;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.schema.Entity;
import com.yangdb.fuse.model.schema.FilterQuery;
import com.yangdb.fuse.model.schema.IndexProvider;
import com.yangdb.fuse.model.schema.MaterializedDefinition;
import com.yangdb.fuse.model.schema.MaterializedStatus;
import com.yangdb.fuse.opensearch.client.RestCallAction;
import org.opensearch.transport.client.Client;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Builds, refreshes and drops the index of a materialized entity ({@link MaterializedDefinition}, ROADMAP F51.3) with an
 * OpenSearch index transform, when asked and only then. Three things on the cluster belong to an entity: its index
 * ({@code _meta.yangdb} says what it was built from), and a transform and an ingest pipeline, both named
 * {@code yangdb-<index>}. The engine keeps no state of its own.
 */
public class MaterializedEntities {
    /** off by default: the engine's role needs to manage transforms and pipelines, and to write the entities' indices */
    public static final String ENABLED = "fuse.materialized.enabled";

    private static final Logger logger = LoggerFactory.getLogger(MaterializedEntities.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String TRANSFORMS = "/_plugins/_transform/";
    private static final String PIPELINES = "/_ingest/pipeline/";
    private static final String TITLE = "Materialized entity";
    private static final int PAGE_SIZE = 1000;
    private static final Set<String> WHOLE = new HashSet<>(Arrays.asList("byte", "short", "integer", "long"));
    private static final Set<String> DECIMAL = new HashSet<>(Arrays.asList("half_float", "float", "double", "scaled_float"));

    //region Constructors
    @Inject
    public MaterializedEntities(@Named(ExecutorModule.globalClient) Client client, IndexProviderFactory providers,
                                OntologyProvider ontologies, @Named(ENABLED) boolean enabled) {
        this.client = client;
        this.providers = providers;
        this.ontologies = ontologies;
        this.enabled = enabled;
    }
    //endregion

    //region Public
    public boolean isEnabled() {
        return enabled;
    }

    /** creates the entity's index and starts filling it; refused when the index exists */
    public MaterializedStatus build(String ontology, String entity) {
        MaterializedDefinition definition = definition(ontology, entity);
        if (mappingOf(definition.getIndex()).isPresent()) {
            throw conflict("the index " + definition.getIndex() + " exists already: drop the entity first, or give \"index\" a new name");
        }
        refuseWhileRunning(definition); // of an index that was deleted by hand
        JsonNode source = check(ontology, definition);
        boolean aliased = !definition.getReadAs().equals(definition.getIndex()) && !mappingOf(definition.getReadAs()).isPresent();
        call("PUT", "/" + definition.getIndex(), index(ontology, definition, source, aliased));
        try {
            call("PUT", PIPELINES + id(definition), pipeline(definition, source));
            startTransform(definition, source);
        } catch (RuntimeException e) {
            // so that the next build isn't refused for the index of this one. The transform too: its call may have timed out
            // here and succeeded there
            for (String created : Arrays.asList(TRANSFORMS + id(definition) + "?force=true", PIPELINES + id(definition), "/" + definition.getIndex())) {
                try {
                    delete(created);
                } catch (RuntimeException left) {
                    e.addSuppressed(left);
                }
            }
            throw e;
        }
        return status(definition, MaterializedStatus.RUNNING);
    }

    /**
     * runs the transform again: entities are added and updated in place, never deleted. The transform is created anew,
     * because a failed one would go on after the last key it had read and leave the entities before it as they were.
     */
    public MaterializedStatus refresh(String ontology, String entity) {
        MaterializedDefinition definition = definition(ontology, entity);
        JsonNode built = builtFrom(ontology, definition).orElseThrow(() -> conflict("it is not built: build it first"));
        String rebuild = " since the index " + definition.getIndex() + " was built: drop it and build it again, or give \"index\" a new name and build that";
        if (!built.at("/_meta/yangdb/definition").equals(asWritten(definition))) {
            throw conflict("its definition has changed" + rebuild);
        }
        refuseWhileRunning(definition);
        JsonNode source = check(ontology, definition);
        // field by field: an index template that matches the index's name may have added others
        JsonNode expected = index(ontology, definition, source, false).at("/mappings/properties");
        for (Iterator<String> fields = expected.fieldNames(); fields.hasNext(); ) {
            String field = fields.next();
            String was = built.path("properties").path(field).path("type").asText();
            String is = expected.path(field).path("type").asText();
            if (!was.equals(is)) {
                throw conflict("the types of the source's fields have changed (" + field + " is " + was + ", and would be " + is + ")" + rebuild);
            }
        }
        call("PUT", PIPELINES + id(definition), pipeline(definition, source));
        startTransform(definition, source);
        return status(definition, MaterializedStatus.RUNNING);
    }

    public MaterializedStatus status(String ontology, String entity) {
        MaterializedDefinition definition = definition(ontology, entity);
        return builtFrom(ontology, definition).isPresent() ? read(entity, definition.getIndex()) : status(definition, MaterializedStatus.NONE);
    }

    /**
     * deletes the transform, the index and the pipeline. Not during a run, which OpenSearch can't break off: it would
     * create the index again, and hold the transform's lock against the next build.
     */
    public MaterializedStatus drop(String ontology, String entity) {
        MaterializedDefinition definition = definition(ontology, entity);
        builtFrom(ontology, definition);
        refuseWhileRunning(definition);
        delete(TRANSFORMS + id(definition));
        delete("/" + definition.getIndex());
        delete(PIPELINES + id(definition));
        return status(definition, MaterializedStatus.NONE);
    }

    /**
     * for a query's profile: how old each materialized entity of the ontology is, in the index queries read now (behind
     * an alias that need not be the one the definition names). Never fails: a status is then {@code unknown}.
     */
    public List<MaterializedStatus> read(String ontology) {
        List<MaterializedStatus> read = new ArrayList<>();
        if (!enabled) {
            return read;
        }
        for (Entity entity : providers.get(ontology).map(IndexProvider::getEntities).orElseGet(ArrayList::new)) {
            Optional<MaterializedDefinition> found = MaterializedDefinition.of(entity);
            if (!found.isPresent()) {
                continue;
            }
            MaterializedDefinition definition = found.get();
            try {
                Iterator<String> indices = mappingOf(definition.getReadAs()).map(JsonNode::fieldNames)
                        .orElseThrow(() -> new IllegalStateException("no index " + definition.getReadAs()));
                while (indices.hasNext()) {
                    MaterializedStatus status = read(definition.getEntity(), indices.next());
                    // without the failure: a profile's reader need not be an admin
                    read.add(new MaterializedStatus(status.getEntity(), status.getIndex(), status.getStatus(), status.getLastRun(), null));
                }
            } catch (RuntimeException e) {
                logger.warn("the last run of {} {} is not known: {}", ontology, definition.getEntity(), message(e));
                read.add(new MaterializedStatus(definition.getEntity(), definition.getReadAs(), MaterializedStatus.UNKNOWN, null, null));
            }
        }
        return read;
    }
    //endregion

    //region The definition
    private MaterializedDefinition definition(String ontology, String entity) {
        IndexProvider provider = providers.get(ontology).orElseThrow(() -> notFound("no index provider is registered for " + ontology));
        return provider.getEntity(entity).flatMap(MaterializedDefinition::of)
                .orElseThrow(() -> notFound("the index provider of " + ontology + " has no materialized entity " + entity));
    }

    /** what decides the entities' content: a change of it needs a new build */
    private static ObjectNode asWritten(MaterializedDefinition definition) {
        ObjectNode written = JSON.createObjectNode().put("idField", definition.getIdField());
        ObjectNode block = JSON.valueToTree(definition.getBlock());
        block.remove("index"); // where it is, not what it is
        written.set(MaterializedDefinition.MATERIALIZED, block);
        return written;
    }

    /**
     * what only the cluster can tell: the types of the fields the definition names, and that no text key contains the
     * separator of the id. The pipeline checks the separator again, for a document written meanwhile.
     *
     * @return the source's mapping
     */
    private JsonNode check(String ontology, MaterializedDefinition definition) {
        JsonNode source = mappingOf(definition.getSource()).map(found -> found.get(definition.getSource()))
                .orElseThrow(() -> refusal("the source " + definition.getSource() + " is not the name of an index (an alias is not enough)"))
                .path("mappings");
        for (MaterializedDefinition.Key key : definition.getKeys()) {
            String type = type(source, key.field);
            if (key.interval != null ? !"date".equals(type) : !"keyword".equals(type) && !WHOLE.contains(type)) {
                throw refusal("the key field " + key.field + " is " + type + ": a key is a keyword or a whole number, or a date with an \"interval\"");
            }
        }
        if (definition.getIdParts().isEmpty() && !"keyword".equals(type(source, definition.getKeys().get(0).field))) {
            throw refusal("a key that is not a keyword needs an \"idTemplate\": an id is text");
        }
        for (MaterializedDefinition.Value value : definition.getValues()) {
            if (value.field != null) {
                String type = type(source, value.field);
                boolean date = "date".equals(type) && (value.function == MaterializedDefinition.Function.min || value.function == MaterializedDefinition.Function.max);
                if (!date && !WHOLE.contains(type) && !DECIMAL.contains(type)) {
                    throw refusal(value.function + " of the field " + value.field + ", which is " + type + ", is not supported");
                }
            }
        }
        if (definition.getQuery() != null) {
            FilterQuery.fields(definition.getQuery()).forEach(field -> type(source, field));
        }
        checkOntology(ontology, definition);
        checkSeparator(definition, source);
        return source;
    }

    private void checkOntology(String ontology, MaterializedDefinition definition) {
        Ontology.Accessor accessor = new Ontology.Accessor(ontologies.get(ontology)
                .orElseThrow(() -> notFound("no ontology " + ontology + " is registered")));
        Set<String> written = new HashSet<>();
        written.add(definition.getIdField());
        definition.getKeys().forEach(key -> written.add(key.name));
        definition.getValues().forEach(value -> written.add(value.name));
        // by name, not by eType: as queries find the provider's entities
        for (String property : accessor.entity$(definition.getEntity()).getProperties()) {
            if (!written.contains(property)) {
                throw refusal("the ontology's property " + property + " is neither a key nor a value of its definition");
            }
        }
    }

    private void checkSeparator(MaterializedDefinition definition, JsonNode source) {
        if (definition.getSeparator() == null) {
            return;
        }
        for (MaterializedDefinition.Key key : definition.getKeys()) {
            if (!"keyword".equals(type(source, key.field))) {
                continue;
            }
            ObjectNode search = JSON.createObjectNode().put("size", 1).put("_source", false);
            ObjectNode query = selection(definition);
            query.with("bool").withArray("filter").addObject().with("wildcard").with(key.field)
                    .put("value", "*" + definition.getSeparator().replaceAll("[*?\\\\]", "\\\\$0") + "*");
            search.set("query", query);
            // a shard that doesn't answer must not count as "none found"
            JsonNode hits = call("POST", "/" + definition.getSource() + "/_search?allow_partial_search_results=false", search).path("hits").path("hits");
            if (hits.size() > 0) {
                throw refusal("a value of " + key.field + " contains the id's separator \"" + definition.getSeparator() + "\" (document "
                        + hits.get(0).path("_id").asText() + "), so two entities could get the same id: use another character in \"idTemplate\"");
            }
        }
    }

    /** the type of a field in an index's mapping, multi-fields included; refused when it isn't there or is nested */
    private static String type(JsonNode mapping, String path) {
        JsonNode at = mapping;
        for (String step : path.split("\\.")) {
            JsonNode next = at.path("properties").path(step);
            at = next.isMissingNode() ? at.path("fields").path(step) : next;
            if ("nested".equals(at.path("type").asText())) {
                throw refusal("the field " + path + " is inside nested documents, which a transform can't read");
            }
        }
        if (at.isMissingNode()) {
            throw refusal("the source has no field " + path);
        }
        return at.path("type").asText("object");
    }
    //endregion

    //region What is created
    private static String id(MaterializedDefinition definition) {
        return id(definition.getIndex());
    }

    private static String id(String index) {
        return "yangdb-" + index;
    }

    private static ObjectNode index(String ontology, MaterializedDefinition definition, JsonNode source, boolean aliased) {
        ObjectNode index = JSON.createObjectNode();
        index.with("settings").put("index.default_pipeline", id(definition));
        ObjectNode mapping = index.with("mappings").put("dynamic", false);
        mapping.with("_meta").with("yangdb").put("ontology", ontology).put("entity", definition.getEntity())
                .set("definition", asWritten(definition));
        ObjectNode fields = mapping.with("properties");
        fields.with(definition.getIdField()).put("type", "keyword");
        for (MaterializedDefinition.Key key : definition.getKeys()) {
            fields.with(key.name).put("type", stored(type(source, key.field)));
        }
        for (MaterializedDefinition.Value value : definition.getValues()) {
            fields.with(value.name).put("type", stored(value, source));
        }
        if (aliased) {
            index.with("aliases").with(definition.getReadAs());
        }
        return index;
    }

    private static String stored(String sourceType) {
        return WHOLE.contains(sourceType) ? "long" : DECIMAL.contains(sourceType) ? "double" : sourceType;
    }

    private static String stored(MaterializedDefinition.Value value, JsonNode source) {
        switch (value.function) {
            case count:
                return "long";
            case avg:
                return "double";
            default:
                return stored(type(source, value.field));
        }
    }

    private void startTransform(MaterializedDefinition definition, JsonNode source) {
        delete(TRANSFORMS + id(definition));
        ObjectNode body = JSON.createObjectNode();
        ObjectNode transform = body.with("transform")
                .put("description", "YANG-DB: the materialized entity " + definition.getEntity())
                .put("enabled", true).put("continuous", false).put("page_size", PAGE_SIZE)
                .put("source_index", definition.getSource()).put("target_index", definition.getIndex());
        // one run per call. The schedule only says when it starts: at its next minute, some seconds from now
        transform.with("schedule").with("interval").put("start_time", System.currentTimeMillis() - 55_000)
                .put("period", 1).put("unit", "Minutes");
        transform.set("data_selection_query", selection(definition));
        for (MaterializedDefinition.Key key : definition.getKeys()) {
            ObjectNode group = transform.withArray("groups").addObject().with(key.interval == null ? "terms" : "date_histogram")
                    .put("source_field", key.field).put("target_field", key.name);
            if (key.interval != null) {
                group.put("fixed_interval", key.interval);
            }
        }
        for (MaterializedDefinition.Value value : definition.getValues()) {
            if (value.field != null) {
                transform.with("aggregations").with(value.name).with(value.function.name()).put("field", value.field);
            }
        }
        call("PUT", TRANSFORMS + id(definition), body);
    }

    /** the documents that take part: a transform would also make a group for those without a key */
    private static ObjectNode selection(MaterializedDefinition definition) {
        ObjectNode query = JSON.createObjectNode();
        ArrayNode filter = query.with("bool").withArray("filter");
        if (definition.getQuery() != null) {
            filter.add((JsonNode) JSON.valueToTree(definition.getQuery()));
        }
        definition.getKeys().forEach(key -> filter.addObject().with("exists").put("field", key.field));
        return query;
    }

    /**
     * makes the entity of what the transform writes: the id, numbers of the type the index has (the transform writes
     * 56.0 for a count), no value where no document had one (it writes Infinity, NaN or the largest long), and no
     * {@code _doc_count}, with which later aggregations would count the entity as many
     */
    private static ObjectNode pipeline(MaterializedDefinition definition, JsonNode source) {
        StringBuilder script = new StringBuilder();
        for (MaterializedDefinition.Key key : definition.getKeys()) {
            if (!"keyword".equals(type(source, key.field))) {
                script.append(String.format("ctx.%1$s = ((Number) ctx.%1$s).longValue(); ", key.name));
            } else if (definition.getSeparator() != null) {
                script.append(String.format("if (ctx.%s.contains(%s)) { throw new IllegalArgumentException(%s); } ", key.name,
                        quoted(definition.getSeparator()), quoted("a value of " + key.field + " contains the id's separator " + definition.getSeparator())));
            }
        }
        for (MaterializedDefinition.Value value : definition.getValues()) {
            if (value.function == MaterializedDefinition.Function.count) {
                script.append(String.format("ctx.%s = ((Number) ctx._doc_count).longValue(); ", value.name));
                continue;
            }
            // min, max and avg of no value; a sum of none is 0
            script.append(String.format("if (!(ctx.%1$s instanceof Number) || Double.isInfinite(((Number) ctx.%1$s).doubleValue())"
                    + " || Double.isNaN(((Number) ctx.%1$s).doubleValue())", value.name));
            String type = stored(value, source);
            if ("date".equals(type)) {
                script.append(String.format(" || ((Number) ctx.%1$s).longValue() == Long.MAX_VALUE || ((Number) ctx.%1$s).longValue() == Long.MIN_VALUE", value.name));
            }
            script.append(String.format(") { ctx.remove('%s'); } ", value.name));
            if (!"double".equals(type)) {
                script.append(String.format("else { ctx.%1$s = ((Number) ctx.%1$s).longValue(); } ", value.name));
            }
        }
        if (!definition.getIdParts().isEmpty()) {
            List<String> parts = new ArrayList<>();
            // starts with text, so that + joins texts also when the first part is a number
            parts.add("''");
            for (String[] part : definition.getIdParts()) {
                parts.add(part[0] != null ? quoted(part[0]) : "ctx." + part[1]);
            }
            script.append("ctx.").append(definition.getIdField()).append(" = ").append(String.join(" + ", parts)).append("; ");
            // the transform's own document id is a hash of the keys joined by ':', the same for "a:b", "c" and "a", "b:c"
            script.append("ctx._id = ctx.").append(definition.getIdField()).append("; ");
        }
        script.append("ctx.remove('_doc_count');");
        ObjectNode pipeline = JSON.createObjectNode().put("description", "YANG-DB: the materialized entity " + definition.getEntity());
        pipeline.withArray("processors").addObject().with("script").put("source", script.toString());
        return pipeline;
    }

    /** a Painless string */
    private static String quoted(String text) {
        return "'" + text.replace("\\", "\\\\").replace("'", "\\'") + "'";
    }
    //endregion

    //region The cluster
    private MaterializedStatus read(String entity, String index) {
        RestCallAction.Answer transform = answer("GET", TRANSFORMS + id(index), null);
        if (isMissing(transform)) {
            return new MaterializedStatus(entity, index, MaterializedStatus.NONE, null, null);
        }
        // a run's end is recorded first, then the transform is disabled: enabled means that a run is due or under way,
        // also when _explain still tells of the one before
        return ok(transform, "GET", TRANSFORMS + id(index)).path("transform").path("enabled").asBoolean()
                ? new MaterializedStatus(entity, index, MaterializedStatus.RUNNING, null, null) : explain(entity, index);
    }

    /** the last run of the index's transform, as OpenSearch recorded it */
    private MaterializedStatus explain(String entity, String index) {
        JsonNode metadata = call("GET", TRANSFORMS + id(index) + "/_explain", null).path(id(index)).path("transform_metadata");
        String status = metadata.path("status").asText();
        switch (status) {
            case "init":
            case "started":
                return new MaterializedStatus(entity, index, MaterializedStatus.RUNNING, null, null);
            case "finished":
                return new MaterializedStatus(entity, index, MaterializedStatus.FINISHED,
                        Instant.ofEpochMilli(metadata.path("last_updated_at").asLong()).toString(), null);
            case "failed":
                return new MaterializedStatus(entity, index, MaterializedStatus.FAILED, null, metadata.path("failure_reason").asText());
            case "stopped":
                return new MaterializedStatus(entity, index, MaterializedStatus.STOPPED, null, null);
            default:
                return new MaterializedStatus(entity, index, MaterializedStatus.UNKNOWN, null, null);
        }
    }

    private static MaterializedStatus status(MaterializedDefinition definition, String status) {
        return new MaterializedStatus(definition.getEntity(), definition.getIndex(), status, null, null);
    }

    private void refuseWhileRunning(MaterializedDefinition definition) {
        if (MaterializedStatus.RUNNING.equals(read(definition.getEntity(), definition.getIndex()).getStatus())) {
            throw conflict("a run is under way: wait until its status is finished or failed");
        }
    }

    /**
     * the mapping of the entity's index, which says what it was built from, or empty when there is no such index
     *
     * @throws FuseError.FuseErrorException when the index is not this entity's: it is never written or deleted
     */
    private Optional<JsonNode> builtFrom(String ontology, MaterializedDefinition definition) {
        Optional<JsonNode> built = mappingOf(definition.getIndex())
                .map(found -> found.path(definition.getIndex()).path("mappings"));
        if (built.isPresent() && !(ontology.equals(built.get().at("/_meta/yangdb/ontology").asText())
                && definition.getEntity().equals(built.get().at("/_meta/yangdb/entity").asText()))) {
            throw conflict("the index " + definition.getIndex() + " was not built for this entity, so it is left alone");
        }
        return built;
    }

    /** {@code {index: {mappings: ...}}} of an index, or of each index of an alias; empty when the name is unknown */
    private Optional<JsonNode> mappingOf(String name) {
        RestCallAction.Answer answer = answer("GET", "/" + name + "/_mapping", null);
        return answer.getStatus() == 404 ? Optional.empty() : Optional.of(ok(answer, "GET", "/" + name + "/_mapping"));
    }

    private void delete(String endpoint) {
        RestCallAction.Answer answer = answer("DELETE", endpoint, null);
        if (!isMissing(answer)) {
            ok(answer, "DELETE", endpoint);
        }
    }

    /** 404, or the transform API's 400 on a cluster that never had a transform */
    private static boolean isMissing(RestCallAction.Answer answer) {
        return answer.getStatus() == 404 || answer.getStatus() == 400 && answer.getBody().contains("missing system index");
    }

    private JsonNode call(String method, String endpoint, JsonNode body) {
        return ok(answer(method, endpoint, body), method, endpoint);
    }

    private RestCallAction.Answer answer(String method, String endpoint, JsonNode body) {
        return client.execute(RestCallAction.INSTANCE, new RestCallAction.Call(method, endpoint, body == null ? null : body.toString())).actionGet();
    }

    private static JsonNode ok(RestCallAction.Answer answer, String method, String endpoint) {
        JsonNode body;
        try {
            body = JSON.readTree(answer.getBody());
        } catch (JsonProcessingException e) {
            body = JSON.createObjectNode();
        }
        if (answer.getStatus() < 300) {
            return body;
        }
        String message = "OpenSearch answered " + answer.getStatus() + " to " + method + " " + endpoint + ": "
                + body.path("error").path("reason").asText("no reason given");
        throw new FuseError.FuseErrorException(message, answer.getStatus() == 409 || message.contains("already exists")
                ? new FuseError.Conflict(TITLE, message) : new FuseError(TITLE, message));
    }
    //endregion

    //region Errors
    private static String message(RuntimeException e) {
        return e instanceof FuseError.FuseErrorException ? ((FuseError.FuseErrorException) e).getError().getErrorDescription() : e.toString();
    }

    private static FuseError.FuseErrorException refusal(String message) {
        return new FuseError.FuseErrorException(message, new FuseError.Refusal(TITLE, message));
    }

    private static FuseError.FuseErrorException conflict(String message) {
        return new FuseError.FuseErrorException(message, new FuseError.Conflict(TITLE, message));
    }

    private static FuseError.FuseErrorException notFound(String message) {
        return new FuseError.FuseErrorException(message, new FuseError.NotFound(TITLE, message));
    }
    //endregion

    private final Client client;
    private final IndexProviderFactory providers;
    private final OntologyProvider ontologies;
    private final boolean enabled;
}
