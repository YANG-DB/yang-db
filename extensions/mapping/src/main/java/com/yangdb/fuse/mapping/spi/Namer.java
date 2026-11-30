package com.yangdb.fuse.mapping.spi;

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

import java.util.List;

/**
 * Names for the suggested elements. The namer with the highest {@link #priority()} is used; the built-in one
 * ({@code InflectorNamer}) has priority 0. A namer may answer null to defer to the built-in one for that element.
 * Names are suggestions: the user renames freely.
 */
public interface Namer {
    String name();

    default int priority() {
        return 0;
    }

    /** the entity whose documents are an index ({@code otel_spans} -> {@code Span}) */
    String entityOfIndex(String index);

    /**
     * The entity a key field refers to, from one or more fields that hold its ids ({@code OriginAirportID} +
     * {@code DestAirportID} -> {@code Airport}; {@code serviceName} -> {@code Service})
     */
    String entityOfFields(List<String> fields);

    /** the relationship from an entity to another through a field ({@code OriginAirportID} -> {@code OriginAirport}) */
    String relationOfField(String sourceType, String field, String targetType);

    /**
     * The property of an entity read from a field the key determines, relative to the key's field
     * ({@code OriginCityName} for the key {@code OriginAirportID} -> {@code cityName})
     */
    String propertyOfField(String keyField, String field);
}
