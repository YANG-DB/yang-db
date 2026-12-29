package com.yangdb.fuse.executor.modules.discrete;

/*-
 * #%L
 * fuse-dv-core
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

import com.google.inject.Binder;
import com.google.inject.multibindings.Multibinder;
import com.yangdb.fuse.dispatcher.cursor.CompositeCursorFactory.Binding;
import com.yangdb.fuse.dispatcher.modules.ModuleBase;
import com.yangdb.fuse.executor.cursor.discrete.*;
import com.yangdb.fuse.executor.ontology.schema.load.LoadSettings;
import com.yangdb.fuse.executor.projection.ProjectionProgressRegistry;
import com.yangdb.fuse.model.transport.cursor.*;
import com.typesafe.config.Config;
import org.jooby.Env;

/**
 * Created by Roman on 7/7/2018.
 */
public class CursorsModule extends ModuleBase {
    //region ModuleBase Implementation
    @Override
    protected void configureInner(Env env, Config config, Binder binder) throws Throwable {
        // F18: paths and forwardPaths answer a RETURN with an aggregate with a table of its groups
        long maxGroups = AggregateCursor.maxGroups(config);
        Multibinder.newSetBinder(binder, Binding.class).addBinding().toInstance(new Binding(
                CreatePathsCursorRequest.CursorType,
                CreatePathsCursorRequest.class,
                new AggregateCursor.Factory(new PathsTraversalCursor.Factory(), maxGroups)));

        Multibinder.newSetBinder(binder, Binding.class).addBinding().toInstance(new Binding(
                CreateForwardOnlyPathTraversalCursorRequest.CursorType,
                CreateForwardOnlyPathTraversalCursorRequest.class,
                new AggregateCursor.Factory(new ForwardOnlyPathsTraversalCursor.Factory(), maxGroups)));

        Multibinder.newSetBinder(binder, Binding.class).addBinding().toInstance(new Binding(
                CountCursorRequest.CursorType,
                CountCursorRequest.class,
                new CountTraversalCursor.Factory()));

        Multibinder.newSetBinder(binder, Binding.class).addBinding().toInstance(new Binding(
                FindPathTraversalCursorRequest.CursorType,
                FindPathTraversalCursorRequest.class,
                new FindPathsTraversalCursor.Factory()));

        Multibinder.newSetBinder(binder, Binding.class).addBinding().toInstance(new Binding(
                CreateGraphCursorRequest.CursorType,
                CreateGraphCursorRequest.class,
                new GraphTraversalCursor.Factory()));

        // F27: the distinct nodes and edges a query matched, with the hop each was reached at
        Multibinder.newSetBinder(binder, Binding.class).addBinding().toInstance(new Binding(
                CreateSubgraphCursorRequest.CursorType,
                CreateSubgraphCursorRequest.class,
                new SubgraphTraversalCursor.Factory()));

        // F29: a search restricted to the nodes the traversal reached under one tag
        Multibinder.newSetBinder(binder, Binding.class).addBinding().toInstance(new Binding(
                CreateNeighbourhoodCursorRequest.CursorType,
                CreateNeighbourhoodCursorRequest.class,
                new NeighbourhoodCursor.Factory(NeighbourhoodCursor.Factory.maxIdsCap(config),
                        com.yangdb.fuse.core.driver.TraversalBudgetSettings.fromConfig(config))));

        // the graphQL cursor is bound by the GraphQL extension (extensions/graphql)

        Multibinder.newSetBinder(binder, Binding.class).addBinding().toInstance(new Binding(
                CreateGraphHierarchyCursorRequest.CursorType,
                CreateGraphHierarchyCursorRequest.class,
                new NewGraphHierarchyTraversalCursor.Factory()));

        Multibinder.newSetBinder(binder, Binding.class).addBinding().toInstance(new Binding(
                CreateHierarchyFlattenCursorRequest.CursorType,
                CreateHierarchyFlattenCursorRequest.class,
                new HierarchyFlattenCursor.Factory()));

        Multibinder.newSetBinder(binder, Binding.class).addBinding().toInstance(new Binding(
                CreateInnerQueryCursorRequest.CursorType,
                CreateInnerQueryCursorRequest.class,
                new InnerQueryCursor.Factory()));

        Multibinder.newSetBinder(binder, Binding.class).addBinding().toInstance(new Binding(
                CreateCsvCursorRequest.CursorType,
                CreateCsvCursorRequest.class,
                new CsvTraversalCursor.Factory()));

        // one progress registry per engine: the cursor writes it, GET /fuse/query/{id}/projection/progress reads it
        ProjectionProgressRegistry progress = new ProjectionProgressRegistry(
                config.hasPath("fuse.projection.async.threads") ? config.getInt("fuse.projection.async.threads")
                        : ProjectionProgressRegistry.DEFAULT_THREADS);
        binder.bind(ProjectionProgressRegistry.class).toInstance(progress);
        Multibinder.newSetBinder(binder, Binding.class).addBinding().toInstance(new Binding(
                ProjectionCursorRequest.CursorType,
                ProjectionCursorRequest.class,
                new IndexProjectionCursor.Factory(progress,
                        config.hasPath(IndexProjectionCursor.BULKS_IN_FLIGHT) ? config.getInt(IndexProjectionCursor.BULKS_IN_FLIGHT)
                                : IndexProjectionCursor.DEFAULT_BULKS_IN_FLIGHT,
                        LoadSettings.fromConfig(config))));
    }
    //endregion
}
