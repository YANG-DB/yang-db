package com.yangdb.fuse.mapping.rules;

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

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** What a field's name says about it, for the built-in rules. */
public final class Names {
    private Names() {
    }

    private static final Pattern ID_LIKE = Pattern.compile("(?:[_.-]?id|ID|Id|Key|key|Num|_num|Code|_code|Uuid|UUID|_uuid)$");
    private static final Pattern NAME_LIKE = Pattern.compile("(?:Name|_name)$");
    /** fields that describe their document rather than refer to something else */
    private static final Set<String> LABELS = new HashSet<>(Arrays.asList(
            "name", "title", "label", "description", "message", "body", "text", "summary", "comment", "notes"));

    /** named like an identifier: spanId, OriginAirportID, customer_id, FlightNum */
    public static boolean idLike(String field) {
        return ID_LIKE.matcher(last(field)).find();
    }

    /** named like the name of something: serviceName, carrier_name */
    public static boolean nameLike(String field) {
        return NAME_LIKE.matcher(last(field)).find();
    }

    /** a label of its own document (name, title, …): never an entity */
    public static boolean label(String field) {
        return LABELS.contains(last(field).toLowerCase(Locale.ROOT));
    }

    /** a property name for a field path: the last segment, or the path with underscores when nested in objects */
    public static String propertyName(String path) {
        return path.replace('.', '_');
    }

    static String last(String field) {
        return field.contains(".") ? field.substring(field.lastIndexOf('.') + 1) : field;
    }
}
