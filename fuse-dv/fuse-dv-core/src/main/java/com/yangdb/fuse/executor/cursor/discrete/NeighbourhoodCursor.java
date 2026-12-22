package com.yangdb.fuse.executor.cursor.discrete;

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

import com.typesafe.config.Config;
import com.yangdb.fuse.core.driver.TraversalBudgetSettings;
import com.yangdb.fuse.dispatcher.cursor.Cursor;
import com.yangdb.fuse.dispatcher.cursor.CursorFactory;
import com.yangdb.fuse.executor.cursor.BaseCursor;
import com.yangdb.fuse.executor.cursor.ReturnProjection;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.NeighbourhoodQueryResult;
import com.yangdb.fuse.model.results.Relationship;
import com.yangdb.fuse.model.transport.cursor.CreateNeighbourhoodCursorRequest;
import com.yangdb.fuse.unipop.controller.search.KnnQueryBuilder;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementPropertySchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.IndexPartitions;
import org.opensearch.action.search.SearchResponse;
import org.opensearch.index.query.BoolQueryBuilder;
import org.opensearch.index.query.QueryBuilder;
import org.opensearch.index.query.QueryBuilders;
import org.opensearch.search.SearchHit;
import org.opensearch.search.aggregations.AggregationBuilders;
import org.opensearch.search.aggregations.Aggregations;
import org.opensearch.search.aggregations.bucket.terms.Terms;
import org.opensearch.search.aggregations.metrics.Stats;
import org.opensearch.search.builder.SearchSourceBuilder;
import org.opensearch.transport.client.Client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * F29: the {@code neighbourhood} cursor, a search restricted to the nodes a traversal reached. It reads the query's
 * matches as the {@code paths} cursor does, collects the distinct ids of the nodes under the request's tag (a node
 * reached on several paths once), and sends one search to that type's index with the ids as an {@code ids} filter: a
 * text query, the k nearest vectors, and / or the most frequent values of a field. The answer is the first page; later
 * pages are empty.
 * <p>
 * Bounds: the traversal runs under the cursor's traversal budgets (F26) as any cursor does; the filter holds at most
 * {@code maxIds} ids (the engine's {@value #MAX_IDS_CONFIG}, default {@value #DEFAULT_MAX_IDS}, lowered by the
 * request). Past it, {@code onBreach: fail} refuses the call and {@code truncate} searches the first {@code maxIds}
 * ids reached, flagged {@code truncated}.
 */
public class NeighbourhoodCursor extends BaseCursor {
    public static final String MAX_IDS_CONFIG = "fuse.neighbourhood.maxIds";
    public static final long DEFAULT_MAX_IDS = 10_000;
    /** the engine's ceiling on its own cap: OpenSearch's default limit on the terms of one query */
    public static final long MAX_IDS_CEILING = 65_536;
    /** the most hits one search returns (OpenSearch's default result window, and k-NN's largest k) */
    public static final int MAX_HITS = 10_000;
    public static final int MAX_AGGREGATE_SIZE = 1000;
    public static final int DEFAULT_AGGREGATE_SIZE = 10;
    /** rows read from the traversal per call while collecting the neighbourhood */
    static final int TRAVERSAL_PAGE = 1000;
    static final String VALUES = "values";
    static final String STATS = "stats";
    private static final List<String> NUMERIC = Arrays.asList("int", "integer", "long", "short", "byte", "float",
            "double", "half_float", "scaled_float", "unsigned_long");

    /** sends the search: the tag's indices and the request body */
    public interface Search {
        SearchResponse run(String[] indices, SearchSourceBuilder source);
    }

    public static class Factory implements CursorFactory {
        public Factory(long maxIdsCap, TraversalBudgetSettings budgets) {
            this.maxIdsCap = maxIdsCap;
            this.budgets = budgets == null ? TraversalBudgetSettings.none() : budgets;
        }

        /** the engine's cap from {@value #MAX_IDS_CONFIG}: default {@value #DEFAULT_MAX_IDS}, at most {@value #MAX_IDS_CEILING} */
        public static long maxIdsCap(Config config) {
            long cap = config != null && config.hasPath(MAX_IDS_CONFIG) ? config.getLong(MAX_IDS_CONFIG) : DEFAULT_MAX_IDS;
            return cap < 1 ? DEFAULT_MAX_IDS : Math.min(cap, MAX_IDS_CEILING);
        }

        @Override
        public Cursor createCursor(Context context) {
            TraversalCursorContext traversal = (TraversalCursorContext) context;
            CreateNeighbourhoodCursorRequest request = (CreateNeighbourhoodCursorRequest) traversal.getCursorRequest();
            Target target = Target.resolve(request, traversal.getQueryResource().getAsgQuery(),
                    traversal.getOntology() == null ? null : new Ontology.Accessor(traversal.getOntology()),
                    traversal.getSchemaProvider());
            long maxIds = maxIds(maxIdsCap, request.getMaxIds());
            TraversalBudget.OnBreach onBreach = budgets.effective(request.getBudget()).getOnBreach();
            Client client = traversal.getClient();
            return new NeighbourhoodCursor(new PathsTraversalCursor(traversal), request, target, maxIds, onBreach,
                    (indices, source) -> client.prepareSearch(indices).setSource(source).get());
        }

        private final long maxIdsCap;
        private final TraversalBudgetSettings budgets;
    }

    /** the request's maxIds lowers the engine's cap, never raises it */
    static long maxIds(long cap, Long requested) {
        if (requested == null) {
            return cap;
        }
        if (requested < 1) {
            throw refusal("maxIds must be a positive number, was " + requested);
        }
        return Math.min(cap, requested);
    }

    static FuseError.FuseErrorException refusal(String message) {
        String text = "neighbourhood cursor: " + message;
        return new FuseError.FuseErrorException(text, new FuseError.Refusal("neighbourhood", text));
    }

    /** what the search targets: the tag's type, its indices and the fields the request names, checked */
    public static final class Target {
        Target(String tag, String type, List<String> indices, String textField, String knnField,
               String aggregateField, boolean aggregateNumeric) {
            this.tag = tag;
            this.type = type;
            this.indices = indices;
            this.textField = textField;
            this.knnField = knnField;
            this.aggregateField = aggregateField;
            this.aggregateNumeric = aggregateNumeric;
        }

        /**
         * checks the request against the query and the schema
         *
         * @throws FuseError.FuseErrorException a {@link FuseError.Refusal} (400) naming what is wrong
         */
        public static Target resolve(CreateNeighbourhoodCursorRequest request, AsgQuery query, Ontology.Accessor ont,
                                     GraphElementSchemaProvider schemaProvider) {
            String tag = request.getTag();
            if (tag == null || tag.trim().isEmpty()) {
                throw refusal("createCursorRequest.tag is required: the pattern variable whose nodes are the neighbourhood");
            }
            Optional<AsgEBase<EBase>> element = query == null || query.getStart() == null ? Optional.empty()
                    : AsgQueryUtil.getByTag(query.getStart(), tag);
            if (!element.isPresent()) {
                throw refusal("tag '" + tag + "' is not a variable of the query's pattern");
            }
            if (!(element.get().geteBase() instanceof ETyped)) {
                throw refusal("tag '" + tag + "' must be a node with one type, as (" + tag + ":Type)");
            }
            if (!ReturnProjection.of(query, ont).returned(tag)) {
                throw refusal("tag '" + tag + "' must be returned by the query (RETURN " + tag + " or RETURN *)");
            }
            if (request.getText() != null && request.getKnn() != null) {
                throw refusal("text and knn can't be combined in one request (hybrid scoring is not supported)");
            }
            if (request.getKnn() != null && request.getAggregate() != null) {
                throw refusal("aggregate can't be combined with knn: use it alone or with text");
            }
            String type = ((ETyped) element.get().geteBase()).geteType();
            GraphVertexSchema schema = schemaProvider == null ? null
                    : first(schemaProvider.getVertexSchemas(type)).orElse(null);
            List<String> indices = new ArrayList<>();
            if (schema != null) {
                schema.getIndexPartitions().map(IndexPartitions::getIndices).ifPresent(i -> i.forEach(indices::add));
            }
            if (indices.isEmpty()) {
                throw refusal("type '" + type + "' (tag '" + tag + "') has no index of its own to search");
            }

            String textField = null;
            if (request.getText() != null) {
                if (blank(request.getText().getQuery())) {
                    throw refusal("text.query is required");
                }
                textField = request.getText().getField() == null ? null
                        : property(schema, type, request.getText().getField(), "text.field").getName();
            }
            String knnField = null;
            if (request.getKnn() != null) {
                CreateNeighbourhoodCursorRequest.Knn knn = request.getKnn();
                if (blank(knn.getField())) {
                    throw refusal("knn.field is required: a knn_vector property");
                }
                knnField = property(schema, type, knn.getField(), "knn.field").getName();
                if (knn.getVector() == null || knn.getVector().isEmpty() || knn.getVector().contains(null)) {
                    throw refusal("knn.vector is required: a list of numbers");
                }
                if (knn.getK() == null || knn.getK() < 1 || knn.getK() > MAX_HITS) {
                    throw refusal("knn.k must be between 1 and " + MAX_HITS + ", was " + knn.getK());
                }
            }
            String aggregateField = null;
            boolean numeric = false;
            if (request.getAggregate() != null) {
                CreateNeighbourhoodCursorRequest.Aggregate aggregate = request.getAggregate();
                if (blank(aggregate.getField())) {
                    throw refusal("aggregate.field is required");
                }
                Integer size = aggregate.getSize();
                if (size != null && (size < 1 || size > MAX_AGGREGATE_SIZE)) {
                    throw refusal("aggregate.size must be between 1 and " + MAX_AGGREGATE_SIZE + ", was " + size);
                }
                GraphElementPropertySchema property = property(schema, type, aggregate.getField(), "aggregate.field");
                // a text property aggregates on its keyword sub-field (name.keyword), as the exact operators read it
                aggregateField = property.getIndexingSchema(GraphElementPropertySchema.IndexingSchema.Type.exact)
                        .map(GraphElementPropertySchema.IndexingSchema::getName).orElse(property.getName());
                numeric = property.getType() != null && NUMERIC.contains(property.getType().toLowerCase());
            }
            Target resolved = new Target(tag, type, indices, textField, knnField, aggregateField, numeric);
            // F51.1: a Filter entity's query, ANDed into the search so the cursor is safe on its own
            resolved.filterQuery = schema instanceof com.yangdb.fuse.unipop.schemaProviders.FilterVertexSchema ?
                    ((com.yangdb.fuse.unipop.schemaProviders.FilterVertexSchema) schema).getQuery() : null;
            return resolved;
        }

        private static GraphElementPropertySchema property(GraphVertexSchema schema, String type, String name, String what) {
            return schema.getProperty(name).orElseThrow(() ->
                    refusal(what + ": type '" + type + "' has no property '" + name + "'"));
        }

        private static boolean blank(String s) {
            return s == null || s.trim().isEmpty();
        }

        private static <T> Optional<T> first(Iterable<T> items) {
            return items == null || !items.iterator().hasNext() ? Optional.empty() : Optional.of(items.iterator().next());
        }

        public String getTag() {
            return tag;
        }

        public String getType() {
            return type;
        }

        public List<String> getIndices() {
            return indices;
        }

        final String tag;
        final String type;
        final List<String> indices;
        final String textField;
        final String knnField;
        final String aggregateField;
        final boolean aggregateNumeric;
        /** a Filter entity's query (F51.1), or null */
        org.opensearch.index.query.QueryBuilder filterQuery;
    }

    /** the distinct ids reached under the tag, in the order reached, and the cap that cut them short (if any) */
    static final class Reached {
        Reached(Set<String> ids, BudgetBreach breach) {
            this.ids = ids;
            this.breach = breach;
        }

        final Set<String> ids;
        final BudgetBreach breach;
    }

    public NeighbourhoodCursor(Cursor<TraversalCursorContext> cursor, CreateNeighbourhoodCursorRequest request,
                               Target target, long maxIds, TraversalBudget.OnBreach onBreach, Search search) {
        super(cursor.getContext());
        this.cursor = cursor;
        this.request = request;
        this.target = target;
        this.maxIds = maxIds;
        this.onBreach = onBreach == null ? TraversalBudget.OnBreach.fail : onBreach;
        this.search = search;
    }

    @Override
    public NeighbourhoodQueryResult getNextResults(int numResults) {
        NeighbourhoodQueryResult page = new NeighbourhoodQueryResult();
        page.setTag(target.tag);
        page.setType(target.type);
        if (answered != null) {
            // the whole answer was the first page
            page.setQueryId(answered.getQueryId());
            page.setCursorId(answered.getCursorId());
            page.setTimestamp(answered.getTimestamp());
            page.setReached(answered.getReached());
            page.setTotal(answered.getTotal());
            page.setTruncated(answered.getTruncated());
            return page;
        }
        Reached reached = reach(page);
        page.setReached(reached.ids.size());
        page.setTruncated(reached.breach);
        if (request.getAggregate() != null) {
            page.setAggregation(new NeighbourhoodQueryResult.Aggregation(request.getAggregate().getField()));
        }
        if (!reached.ids.isEmpty()) {
            int size = request.getKnn() != null ? request.getKnn().getK() : Math.max(0, Math.min(numResults, MAX_HITS));
            SearchResponse response = search.run(target.indices.toArray(new String[0]),
                    source(request, target, reached.ids, size));
            read(response, request, page);
        }
        answered = page;
        return page;
    }

    /** drains the traversal, keeping the distinct ids under the tag, up to maxIds */
    @SuppressWarnings("unchecked")
    Reached reach(NeighbourhoodQueryResult page) {
        Set<String> ids = new LinkedHashSet<>();
        while (true) {
            AssignmentsQueryResult<Entity, Relationship> rows =
                    (AssignmentsQueryResult<Entity, Relationship>) cursor.getNextResults(TRAVERSAL_PAGE);
            if (page.getQueryId() == null) {
                page.setQueryId(rows.getQueryId());
                page.setCursorId(rows.getCursorId());
                page.setTimestamp(rows.getTimestamp());
            }
            List<Assignment<Entity, Relationship>> assignments = rows.getAssignments();
            for (Assignment<Entity, Relationship> row : assignments) {
                for (Entity entity : row.getEntities()) {
                    if (entity.geteID() == null || entity.geteTag() == null || !entity.geteTag().contains(target.tag)
                            || ids.contains(entity.geteID())) {
                        continue;
                    }
                    if (ids.size() >= maxIds) {
                        BudgetBreach breach = new BudgetBreach(BudgetBreach.MAX_IDS, maxIds, target.tag);
                        if (onBreach != TraversalBudget.OnBreach.truncate) {
                            throw new BudgetExceededException(breach);
                        }
                        return new Reached(ids, breach);
                    }
                    ids.add(entity.geteID());
                }
            }
            if (assignments.size() < TRAVERSAL_PAGE) {
                return new Reached(ids, null);
            }
        }
    }

    /** the search body: the ids as a filter, the request's text or knn query, and its aggregation */
    static SearchSourceBuilder source(CreateNeighbourhoodCursorRequest request, Target target, Collection<String> ids,
                                      int size) {
        QueryBuilder neighbourhood = QueryBuilders.idsQuery().addIds(ids.toArray(new String[0]));
        if (target.filterQuery != null) {
            // F51.1: only the base's documents that are the Filter entity's, here and as the knn filter
            neighbourhood = QueryBuilders.boolQuery().filter(neighbourhood).filter(target.filterQuery);
        }
        SearchSourceBuilder source = new SearchSourceBuilder().size(size).trackTotalHits(true);
        if (request.getKnn() != null) {
            List<Float> vector = request.getKnn().getVector();
            float[] v = new float[vector.size()];
            for (int i = 0; i < v.length; i++) {
                v[i] = vector.get(i);
            }
            source.query(new KnnQueryBuilder(target.knnField, v, request.getKnn().getK(), neighbourhood));
            // the vector is the request's: leave it out of the hits
            source.fetchSource(null, new String[]{target.knnField});
        } else {
            BoolQueryBuilder query = QueryBuilders.boolQuery().filter(neighbourhood);
            if (request.getText() != null) {
                query.must(target.textField != null
                        ? QueryBuilders.matchQuery(target.textField, request.getText().getQuery())
                        : QueryBuilders.queryStringQuery(request.getText().getQuery()));
            }
            source.query(query);
        }
        if (request.getAggregate() != null) {
            int buckets = request.getAggregate().getSize() == null ? DEFAULT_AGGREGATE_SIZE : request.getAggregate().getSize();
            source.aggregation(AggregationBuilders.terms(VALUES).field(target.aggregateField).size(buckets));
            if (target.aggregateNumeric) {
                source.aggregation(AggregationBuilders.stats(STATS).field(target.aggregateField));
            }
        }
        return source;
    }

    /** the hits, the total and the aggregation of the search's response */
    static void read(SearchResponse response, CreateNeighbourhoodCursorRequest request, NeighbourhoodQueryResult page) {
        boolean scored = request.getText() != null || request.getKnn() != null;
        SearchHit[] hits = response.getHits().getHits();
        for (SearchHit hit : hits) {
            page.getHits().add(new NeighbourhoodQueryResult.Hit(hit.getId(),
                    scored && !Float.isNaN(hit.getScore()) ? hit.getScore() : null, hit.getSourceAsMap()));
        }
        // knn's total counts what each shard considered; the hits are the k nearest overall
        page.setTotal(request.getKnn() != null || response.getHits().getTotalHits() == null
                ? hits.length : response.getHits().getTotalHits().value());
        Aggregations aggregations = response.getAggregations();
        if (page.getAggregation() != null && aggregations != null) {
            Terms values = aggregations.get(VALUES);
            if (values != null) {
                for (Terms.Bucket bucket : values.getBuckets()) {
                    page.getAggregation().getValues().add(new NeighbourhoodQueryResult.Value(bucket.getKey(), bucket.getDocCount()));
                }
            }
            Stats stats = aggregations.get(STATS);
            if (stats != null && stats.getCount() > 0) {
                page.getAggregation().setStats(new NeighbourhoodQueryResult.Stats(stats.getCount(), stats.getMin(),
                        stats.getMax(), stats.getAvg(), stats.getSum()));
            }
        }
    }

    private final Cursor<TraversalCursorContext> cursor;
    private final CreateNeighbourhoodCursorRequest request;
    private final Target target;
    private final long maxIds;
    private final TraversalBudget.OnBreach onBreach;
    private final Search search;
    private NeighbourhoodQueryResult answered;
}
