package com.yangdb.fuse.dispatcher.cursor;

/*-
 * #%L
 * fuse-core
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

import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import org.reflections.Reflections;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The cursor request classes by their {@code CursorType} name, scanned from the classpath once (KNOWN_ISSUES Q48).
 * <p>
 * The lookup used to run a new {@link Reflections} scan on every query run. Reflections 0.9.11 reads a jar through the
 * JVM's shared, cached {@link java.util.jar.JarFile} and closes it when its scan ends, so two runs at once closed each
 * other's jar: the other run failed with {@code IllegalStateException: zip file closed}, which {@code /run} returned
 * inside a 2xx answer with no rows. One scan, under a lock, removes the race (and a classpath scan per query).
 */
final class CursorRequestTypes {
    private static final Object LOCK = new Object();
    private static volatile Map<String, Class<? extends CreateCursorRequest>> byName;
    /** how many scans ran: one per JVM (tests) */
    static final AtomicInteger SCANS = new AtomicInteger();

    private CursorRequestTypes() {
    }

    /** every cursor request class by its {@code CursorType}; a failed scan is not kept, the next call scans again */
    static Map<String, Class<? extends CreateCursorRequest>> byName() {
        Map<String, Class<? extends CreateCursorRequest>> types = byName;
        if (types == null) {
            synchronized (LOCK) {
                types = byName;
                if (types == null) {
                    types = scan();
                    byName = types;
                }
            }
        }
        return types;
    }

    private static Map<String, Class<? extends CreateCursorRequest>> scan() {
        SCANS.incrementAndGet();
        Reflections reflections = new Reflections(CreateCursorRequest.class.getPackage().getName());
        Map<String, Class<? extends CreateCursorRequest>> types = new HashMap<>();
        for (Class<? extends CreateCursorRequest> type : reflections.getSubTypesOf(CreateCursorRequest.class)) {
            Object name = cursorTypeName(type);
            if (name == null) {
                continue;
            }
            // a subclass that doesn't declare its own name inherits its parent's: the class that declares it wins
            Class<? extends CreateCursorRequest> other = types.get(name.toString());
            if (other == null || declaresCursorType(type)) {
                types.put(name.toString(), type);
            }
        }
        return Collections.unmodifiableMap(types);
    }

    private static Object cursorTypeName(Class<?> type) {
        try {
            Field field = type.getField(CursorFactory.CURSOR_TYPE);
            return Modifier.isStatic(field.getModifiers()) ? field.get(null) : null;
        } catch (NoSuchFieldException | IllegalAccessException e) {
            return null;
        }
    }

    private static boolean declaresCursorType(Class<?> type) {
        try {
            return type.getField(CursorFactory.CURSOR_TYPE).getDeclaringClass() == type;
        } catch (NoSuchFieldException e) {
            return false;
        }
    }
}
