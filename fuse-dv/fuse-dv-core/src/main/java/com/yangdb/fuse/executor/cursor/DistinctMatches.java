package com.yangdb.fuse.executor.cursor;

/*-
 * #%L
 * fuse-dv-core
 * %%
 * Copyright (C) 2016 - 2019 The Fuse Graph Database Project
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

import com.google.common.hash.HashCode;
import com.google.common.hash.HashFunction;
import com.google.common.hash.Hashing;
import com.yangdb.fuse.model.GlobalConstants;
import org.apache.tinkerpop.gremlin.process.traversal.Path;
import org.apache.tinkerpop.gremlin.structure.Edge;
import org.apache.tinkerpop.gremlin.structure.Element;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.IntFunction;
import java.util.stream.Collectors;

/**
 * One row per distinct match, on every cursor (ROADMAP 7.13). Two paths are the same match when every variable of
 * the pattern (the path's tags) is bound to the same element (kind, type and id); the second one is dropped, however
 * far apart the two come out of the traversal: a cursor keeps one instance across all its pages. A path that uses
 * one relationship twice is not a match either (Cypher's relationship uniqueness, KNOWN_ISSUES Q24).
 * <p>
 * Memory: a match is remembered as a 128-bit hash (about 80 bytes). A cursor remembers at most {@link #maxTracked()}
 * matches ({@value #DEFAULT_MAX_TRACKED} by default, JVM property {@value #MAX_TRACKED_PROPERTY}); past that, new
 * matches are still returned but no longer remembered, so a repeat of one of them could come out again. A warning is
 * logged once per cursor when that happens.
 */
public final class DistinctMatches {
    public static final int DEFAULT_MAX_TRACKED = 1_000_000;
    public static final String MAX_TRACKED_PROPERTY = "fuse.cursor.distinctMatches.max";
    private static final Logger logger = LoggerFactory.getLogger(DistinctMatches.class);
    private static final HashFunction HASH = Hashing.murmur3_128();

    private record Key(long high, long low) {
    }

    private final Set<Key> seen = new HashSet<>();
    private final int maxTracked;
    private boolean full;

    public DistinctMatches() {
        this(Integer.getInteger(MAX_TRACKED_PROPERTY, DEFAULT_MAX_TRACKED));
    }

    public DistinctMatches(int maxTracked) {
        this.maxTracked = maxTracked;
    }

    public int maxTracked() {
        return maxTracked;
    }

    /** true the first time a match comes; false for a repeat, or for a path that uses a relationship twice */
    public boolean firstTime(Path path) {
        if (!usesEachRelationshipOnce(path)) {
            return false;
        }
        HashCode hash = HASH.hashString(key(path), StandardCharsets.UTF_8);
        byte[] bytes = hash.asBytes();
        Key key = new Key(java.nio.ByteBuffer.wrap(bytes, 0, 8).getLong(), java.nio.ByteBuffer.wrap(bytes, 8, 8).getLong());
        if (seen.contains(key)) {
            return false;
        }
        if (seen.size() < maxTracked) {
            seen.add(key);
        } else if (!full) {
            full = true;
            logger.warn("cursor remembers {} distinct matches, the most it keeps ({}): later repeats of newer matches "
                    + "are not dropped", maxTracked, MAX_TRACKED_PROPERTY);
        }
        return true;
    }

    /**
     * Up to {@code numResults} distinct matches: reads {@code source} (the traversal: n -> at most n next paths, fewer
     * only at its end) again when repeats were dropped, so a page is full unless the matches ran out.
     */
    public List<Path> next(IntFunction<List<Path>> source, int numResults) {
        List<Path> out = new ArrayList<>();
        while (out.size() < numResults) {
            int wanted = numResults - out.size();
            List<Path> batch = source.apply(wanted);
            for (Path path : batch) {
                if (firstTime(path)) {
                    out.add(path);
                }
            }
            if (batch.size() < wanted) {
                break;
            }
        }
        return out;
    }

    /**
     * the match: tag -> kind, type and id of each element, in tag order (independent of the plan's walk order). A tag
     * that comes more than once (the levels of a variable-length relationship, F2.2) is numbered by its position, so
     * two paths over the same relationships in a different order are two matches, as in Cypher.
     */
    public static String key(Path path) {
        List<Object> objects = path.objects();
        List<Set<String>> labels = path.labels();
        List<String> parts = new ArrayList<>(objects.size());
        Map<String, Integer> seen = new HashMap<>();
        for (int i = 0; i < objects.size(); i++) {
            if (!(objects.get(i) instanceof Element element) || isPromiseFilter(element)) {
                continue;
            }
            String tag = labels.get(i).isEmpty() ? "" : labels.get(i).iterator().next();
            int occurrence = seen.merge(tag, 1, Integer::sum);
            tag = occurrence == 1 ? tag : tag + "#" + occurrence;
            parts.add(String.join("\u0000", tag, element instanceof Vertex ? "V" : "E", element.label(),
                    String.valueOf(element.id())));
        }
        Collections.sort(parts);
        return String.join("\u0001", parts);
    }

    /**
     * A pattern matches each relationship at most once, as in Cypher: a path that walks back over the relationship it
     * came by ({@code (a)-[r1]->(b)<-[r2]-(c)} with r2 = r1) is not a match. An entity may appear more than once:
     * {@code (s:Service)<-[:Of]-(p)<-[:ChildOf]-(x)-[:Of]->(t:Service)} has t = s whenever a service calls itself
     * (KNOWN_ISSUES Q24). A relationship is its type and id, so relationships of different types read from one
     * document (a span's ChildOf and Of) are different.
     */
    public static boolean usesEachRelationshipOnce(Path path) {
        List<String> relationships = path.objects().stream()
                .filter(element -> element instanceof Edge)
                .map(element -> (Edge) element)
                .filter(edge -> !isPromiseFilter(edge))
                .map(edge -> edge.label() + "\u0000" + edge.id())
                .collect(Collectors.toList());
        return new HashSet<>(relationships).size() == relationships.size();
    }

    private static boolean isPromiseFilter(Element element) {
        return element instanceof Edge && GlobalConstants.Labels.PROMISE_FILTER.equals(element.label());
    }
}
