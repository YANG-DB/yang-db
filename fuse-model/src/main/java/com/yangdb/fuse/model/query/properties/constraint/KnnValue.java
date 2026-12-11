package com.yangdb.fuse.model.query.properties.constraint;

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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ROADMAP F16: the value of a {@link ConstraintOp#knn} constraint, a plain map so it serializes with the query:
 * {@code {"vector": [0.1, 0.2, ...], "k": 10}}.
 */
public final class KnnValue {
    public static final String VECTOR = "vector";
    public static final String K = "k";
    /** OpenSearch k-NN refuses a larger k */
    public static final int MAX_K = 10000;

    private KnnValue() {
    }

    public static Map<String, Object> of(List<? extends Number> vector, int k) {
        if (vector == null || vector.isEmpty()) {
            throw new IllegalArgumentException("knn needs a non-empty vector of numbers");
        }
        if (k < 1 || k > MAX_K) {
            throw new IllegalArgumentException("knn needs k between 1 and " + MAX_K + ", not " + k);
        }
        List<Number> copy = new ArrayList<>();
        for (Number n : vector) {
            if (n == null) {
                throw new IllegalArgumentException("knn needs a vector of numbers, it has a null");
            }
            copy.add(n.floatValue());
        }
        Map<String, Object> value = new LinkedHashMap<>();
        value.put(VECTOR, copy);
        value.put(K, k);
        return value;
    }

    public static boolean isKnn(Constraint constraint) {
        return constraint != null && constraint.getOp() == ConstraintOp.knn;
    }

    /** the vector of a knn value */
    public static float[] vector(Object value) {
        Object v = asMap(value).get(VECTOR);
        if (!(v instanceof List) || ((List<?>) v).isEmpty()) {
            throw new IllegalArgumentException("a knn value needs a non-empty 'vector' list: " + value);
        }
        List<?> list = (List<?>) v;
        float[] out = new float[list.size()];
        for (int i = 0; i < out.length; i++) {
            Object n = list.get(i);
            if (!(n instanceof Number)) {
                throw new IllegalArgumentException("a knn vector holds numbers only, not '" + n + "'");
            }
            out[i] = ((Number) n).floatValue();
        }
        return out;
    }

    /** the k of a knn value */
    public static int k(Object value) {
        Object k = asMap(value).get(K);
        if (!(k instanceof Number)) {
            throw new IllegalArgumentException("a knn value needs a number 'k': " + value);
        }
        return ((Number) k).intValue();
    }

    private static Map<?, ?> asMap(Object value) {
        if (!(value instanceof Map)) {
            throw new IllegalArgumentException("a knn value is a map {vector: [...], k: n}, not " + value);
        }
        return (Map<?, ?>) value;
    }
}
