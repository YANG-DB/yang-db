package com.yangdb.fuse.unipop.controller.utils.map;

/*-
 * #%L
 * fuse-dv-unipop
 * %%
 * Copyright (C) 2016 - 2019 The YangDb Graph Database Project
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

import javaslang.collection.Stream;

import java.util.*;

/**
 * Created by roman.margolis on 19/10/2017.
 */
public class MapHelper {
    //region Public Static Methods
    static public <T> Optional<T> value(Map<String, Object> map, String key) {
        List<T> values = present(map, key);
        return values.isEmpty() ? Optional.empty() : Optional.of(values.get(0));
    }

    /** the values without the nulls an array may hold, which OpenSearch doesn't index */
    static public <T> List<T> present(Map<String, Object> map, String key) {
        return Stream.ofAll(MapHelper.<T>values(map, key)).filter(Objects::nonNull).toJavaList();
    }

    static public <T> List<T> values(Map<String, Object> map, String key) {
        T val = (T)map.get(key);
        if (val != null) {
            return List.class.isAssignableFrom(val.getClass()) ? (List)val : Collections.singletonList(val);
        }

        if (key.indexOf(".") > 0) {
            String[] path = key.split("\\.");
            return values(map, path, 0);
        }

        return Collections.emptyList();
    }

    /** the sub-fields dynamic mapping and common templates add under a text field (name.keyword): the same value */
    private static final java.util.regex.Pattern MULTI_FIELD = java.util.regex.Pattern.compile("\\.(?:keyword|raw|exact)$");

    /**
     * The {@code _source} paths to fetch for these fields: each field, and for a multi-field (name.keyword, which
     * {@code _source} doesn't hold) its parent, whose value it indexes.
     */
    static public String[] sourcePaths(Collection<String> fields) {
        Set<String> out = new LinkedHashSet<>();
        for (String f : fields) {
            out.add(f);
            java.util.regex.Matcher m = MULTI_FIELD.matcher(f);
            if (m.find()) out.add(f.substring(0, m.start()));
        }
        return out.toArray(new String[0]);
    }

    static public boolean containsKey(Map<String, Object> map, String key) {
        boolean mapContainsKey = map.containsKey(key);
        if (mapContainsKey) {
            return true;
        }

        if (key.indexOf(".") > 0) {
            String[] path = key.split("\\.");
            return containsKey(map, path, 0);
        }

        return false;
    }
    //endregion

    //region Private Static Methods
    static private <T> List<T> values(Map<String, Object> map, String[] path, int pathIndex) {
        Object mapValue = null;
        for(int index = pathIndex; index < path.length; index++) {
            mapValue = map.get(path[index]);
            if (mapValue == null) {
                return Collections.emptyList();
            }

            if (Map.class.isAssignableFrom(mapValue.getClass())) {
                map = (Map<String, Object>) mapValue;
            } else {
                if (List.class.isAssignableFrom(mapValue.getClass())) {
                    List<T> list = (List<T>)mapValue;
                    if (list.stream().anyMatch(value -> value instanceof Map)) {
                        final int pathIndexRec = index + 1;
                        return Stream.ofAll(list)
                                .filter(value -> value instanceof Map)
                                .map(value -> (Map<String, Object>)value)
                                .flatMap(listMap -> MapHelper.<T>values(listMap, path, pathIndexRec))
                                .toJavaList();
                    } else {
                        if (index == path.length - 1) {
                            return list;
                        }
                    }
                }

                if (index == path.length - 2) {
                    // a multi-field (name.keyword under the text field name): the document holds the parent's value
                    return List.class.isAssignableFrom(mapValue.getClass()) ? (List<T>) mapValue : Collections.singletonList((T) mapValue);
                }
                if (index < path.length - 1) {
                    return Collections.emptyList();
                }
            }
        }

        return Collections.singletonList((T)mapValue);
    }

    static private boolean containsKey(Map<String, Object> map, String[] path, int pathIndex) {
        Object mapValue = null;
        for(int index = pathIndex; index < path.length; index++) {
            mapValue = map.get(path[index]);
            if (mapValue == null) {
                return false;
            }

            if (Map.class.isAssignableFrom(mapValue.getClass())) {
                map = (Map<String, Object>) mapValue;
            } else {
                if (List.class.isAssignableFrom(mapValue.getClass())) {
                    for(Object obj : (List) mapValue) {
                        if (Map.class.isAssignableFrom(obj.getClass())) {
                            if (containsKey((Map<String, Object>)obj, path, pathIndex + 1)) {
                                return true;
                            }
                        }
                    }
                }

                if (index < path.length - 1) {
                    return false;
                }
            }
        }

        return true;
    }
    //endregion
}
