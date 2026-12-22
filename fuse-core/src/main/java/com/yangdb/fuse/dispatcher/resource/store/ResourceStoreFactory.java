package com.yangdb.fuse.dispatcher.resource.store;

/*-
 * #%L
 * fuse-core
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



import com.google.inject.Inject;
import com.google.inject.name.Named;
import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.PageResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.transport.CreateQueryRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;

public class ResourceStoreFactory implements ResourceStore {
    public static final String injectionName = "ResourceStoreFactory.persistant";
    /** setting: false keeps queries and cursors in memory only, as before F35 */
    public static final String durableName = "fuse.resources.durable";
    private static final Logger LOGGER = LoggerFactory.getLogger(ResourceStoreFactory.class);
    private Collection<ResourceStore> stores;
    private boolean durable = true;

    @Inject(optional = true)
    public void setDurable(@Named(durableName) Boolean durable) {
        this.durable = durable == null || durable;
    }

    /** the in-memory store, which holds the cursors and their pages */
    ResourceStore memoryStore() {
        return stores.iterator().next();
    }

    /** {@link InMemoryResourceStore#doneTtlMillisName} of the in-memory store */
    @Inject(optional = true)
    public void setDoneTtlMillis(@Named(InMemoryResourceStore.doneTtlMillisName) Long doneTtlMillis) {
        final ResourceStore memory = memoryStore();
        if (memory instanceof InMemoryResourceStore)
            ((InMemoryResourceStore) memory).setDoneTtlMillis(doneTtlMillis == null ?
                    InMemoryResourceStore.DEFAULT_DONE_TTL_MILLIS : doneTtlMillis);
    }

    @Inject
    public ResourceStoreFactory(
            @Named(injectionName) ResourceStore store) {
        this.stores = new ArrayList<>();
        //default in memory store
        Arrays.asList(new ResourceStore[]{new InMemoryResourceStore(), store})
                .forEach(((ArrayList<ResourceStore>) this.stores)::add);
    }

    @Override
    public Collection<QueryResource> getQueryResources() {
        return distinct(stores.stream().flatMap(store -> store.getQueryResources().stream()));
    }

    @Override
    public Collection<QueryResource> getQueryResources(Predicate<String> predicate) {
        return distinct(stores.stream().flatMap(store -> store.getQueryResources(predicate).stream()));
    }

    /** a query kept both in memory and in the persistent store is listed once: the in-memory one (it has the cursors) */
    private static Collection<QueryResource> distinct(java.util.stream.Stream<QueryResource> resources) {
        final java.util.Map<String, QueryResource> byId = new java.util.LinkedHashMap<>();
        resources.forEach(q -> byId.putIfAbsent(q.getQueryMetadata().getId(), q));
        return new ArrayList<>(byId.values());
    }

    /** the persistent store, written best-effort: a failure is logged and never fails the request */
    private void persist(String what, java.util.function.Predicate<ResourceStore> write) {
        if (!durable) return;
        final ResourceStore persistent = stores.stream().skip(1).findFirst().orElse(null);
        if (persistent == null) return;
        try {
            write.test(persistent);
        } catch (Exception e) {
            LOGGER.warn("{} not saved to the system index: {}", what, e.toString());
        }
    }

    @Override
    public Optional<QueryResource> getQueryResource(String queryId) {
        if (queryId == null) return Optional.empty();
        return stores.stream().map(store -> store.getQueryResource(queryId))
                .filter(Optional::isPresent)
                .findFirst().orElse(Optional.empty());
    }

    @Override
    public Optional<CursorResource> getCursorResource(String queryId, String cursorId) {
        if (queryId == null || cursorId == null) return Optional.empty();
        return stores.stream().map(store -> store.getCursorResource(queryId, cursorId))
                .filter(Optional::isPresent)
                .findFirst().orElse(Optional.empty());
    }

    @Override
    public Optional<PageResource> getPageResource(String queryId, String cursorId, String pageId) {
        if (queryId == null || cursorId == null || pageId == null) return Optional.empty();
        return stores.stream().map(store -> store.getPageResource(queryId, cursorId, pageId))
                .filter(Optional::isPresent)
                .findFirst().orElse(Optional.empty());
    }

    @Override
    public boolean addQueryResource(QueryResource queryResource) {
        //every query is kept in memory and saved, with its plan (F35.1); not durable: only _stored queries are saved, as before
        if (!durable) {
            return stores.stream().filter(store -> store.test(queryResource.getQueryMetadata().getStorageType()))
                    .findFirst().orElse(stores.iterator().next())
                    .addQueryResource(queryResource);
        }
        final boolean added = stores.iterator().next().addQueryResource(queryResource);
        persist("query " + queryResource.getQueryMetadata().getId(), store -> store.addQueryResource(queryResource));
        return added;
    }

    /** F35.3b: into the in-memory store, not written again to the system index (it is saved there already) */
    @Override
    public boolean keepQueryResource(QueryResource queryResource) {
        final ResourceStore memory = stores.iterator().next();
        if (memory.getQueryResource(queryResource.getQueryMetadata().getId()).isPresent()) return false;
        return memory.addQueryResource(queryResource);
    }

    @Override
    public boolean deleteQueryResource(String queryId) {
        if (queryId == null) return false;
        //every store, so a query saved in both is gone from both
        return stores.stream().map(store -> store.deleteQueryResource(queryId)).reduce(false, Boolean::logicalOr);
    }

    @Override
    public boolean addCursorResource(String queryId, CursorResource cursorResource) {
        if (queryId == null) return false;
        final boolean added = stores.stream().filter(store -> store.getQueryResource(queryId).isPresent())
                .findFirst().orElse(stores.iterator().next())
                .addCursorResource(queryId, cursorResource);
        if (!stores.iterator().next().getQueryResource(queryId).isPresent()) return added;
        final QueryMetadata query = stores.iterator().next().getQueryResource(queryId).get().getQueryMetadata();
        persist("cursor " + queryId + "/" + cursorResource.getCursorId(), store -> store.addCursorResource(queryId, cursorResource, query));
        return added;
    }

    @Override
    public boolean updateCursor(String queryId, String cursorId, String state) {
        if (queryId == null || cursorId == null) return false;
        final boolean[] updated = {false};
        persist("cursor state " + queryId + "/" + cursorId, store -> updated[0] = store.updateCursor(queryId, cursorId, state));
        return updated[0];
    }

    @Override
    public java.util.List<PageResource> getPageResources(String queryId, String cursorId) {
        if (queryId == null || cursorId == null) return java.util.Collections.emptyList();
        return stores.stream().skip(1).findFirst()
                .map(store -> store.getPageResources(queryId, cursorId))
                .orElse(java.util.Collections.emptyList());
    }

    @Override
    public boolean deleteCursorResource(String queryId, String cursorId) {
        if (queryId == null || cursorId == null) return false;
        return stores.stream().map(store -> store.deleteCursorResource(queryId, cursorId)).reduce(false, Boolean::logicalOr);
    }

    @Override
    public boolean addPageResource(String queryId, String cursorId, PageResource pageResource) {
        if (queryId == null || cursorId == null) return false;
        final boolean added = stores.stream().filter(store -> store.getQueryResource(queryId).isPresent())
                .findFirst().orElse(stores.iterator().next())
                .addPageResource(queryId, cursorId, pageResource);
        //F35.2: a finished page of a query this engine holds is saved too, so any engine can read it back
        final Optional<QueryResource> inMemory = stores.iterator().next().getQueryResource(queryId);
        if (pageResource != null && pageResource.isAvailable() && inMemory.isPresent())
            persist("page " + queryId + "/" + cursorId + "/" + pageResource.getPageId(),
                    store -> store.addPageResource(queryId, cursorId, pageResource, inMemory.get().getQueryMetadata()));
        return added;
    }

    @Override
    public boolean deletePageResource(String queryId, String cursorId, String pageId) {
        if (queryId == null || cursorId == null || pageId == null) return false;
        //every store, so a saved page is gone too
        return stores.stream().map(store -> store.deletePageResource(queryId, cursorId, pageId)).reduce(false, Boolean::logicalOr);
    }

    @Override
    public long deleteExpiredPages(long now) {
        return stores.stream().mapToLong(store -> store.deleteExpiredPages(now)).sum();
    }

    @Override
    public boolean test(CreateQueryRequest.StorageType type) {
        return false;
    }
}
