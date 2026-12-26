package com.yangdb.fuse.executor.resource;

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
import com.yangdb.fuse.model.logical.Edge;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.AbstractModule;
import com.google.inject.Guice;
import com.google.inject.TypeLiteral;
import com.google.inject.name.Names;
import com.yangdb.fuse.dispatcher.cursor.CompositeCursorFactory;
import com.yangdb.fuse.executor.ExecutorModule;
import org.junit.Assert;
import org.junit.Test;
import org.opensearch.transport.client.Client;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * Q88: the store lives as long as the engine, so it must not keep the client of the request it was first made for: that
 * client refuses every search once it is older than the request's timeout, and with it each query read back.
 */
public class PersistentResourceStoreClientTest {

    private final List<String> asked = new ArrayList<>();

    /** a client that notes who was asked, and fails */
    private Client client(String name) {
        return (Client) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{Client.class}, (proxy, method, args) -> {
            asked.add(name);
            throw new UnsupportedOperationException(method.getName());
        });
    }

    @Test
    public void testStoreUsesTheEnginesClientNotARequestsOne() {
        PersistentResourceStore store = Guice.createInjector(new AbstractModule() {
            @Override
            protected void configure() {
                bind(Client.class).toInstance(client("request"));
                bind(Client.class).annotatedWith(Names.named(ExecutorModule.globalClient)).toInstance(client("engine"));
                bind(ObjectMapper.class).toInstance(new ObjectMapper());
                bind(new TypeLiteral<Set<CompositeCursorFactory.Binding>>() { }).toInstance(Collections.emptySet());
            }
        }).getInstance(PersistentResourceStore.class);
        try {
            store.getCursorResource("q", "1");
            Assert.fail("the client fails");
        } catch (UnsupportedOperationException e) {
            Assert.assertEquals(Collections.singletonList("engine"), asked);
        }
    }
}
