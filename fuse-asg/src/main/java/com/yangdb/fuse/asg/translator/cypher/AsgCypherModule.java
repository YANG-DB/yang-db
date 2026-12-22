package com.yangdb.fuse.asg.translator.cypher;

/*-
 * #%L
 * fuse-asg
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


import com.yangdb.fuse.extension.QueryLanguages;
import com.yangdb.fuse.model.transport.CreateQueryRequestMetadata;
import com.google.inject.Binder;
import com.google.inject.TypeLiteral;
import com.typesafe.config.Config;
import com.yangdb.fuse.dispatcher.modules.ModuleBase;
import com.yangdb.fuse.dispatcher.query.QueryTransformer;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgShortestPath;
import com.yangdb.fuse.model.asgQuery.AsgVariableLength;
import com.yangdb.fuse.model.query.QueryInfo;
import org.jooby.Env;

import static com.google.inject.name.Names.named;
import static com.yangdb.fuse.asg.translator.cypher.AsgCypherTransformer.transformerName;

/**
 * Created by lior.perry on 22/02/2017.
 */
public class AsgCypherModule extends ModuleBase {
    @Override
    public void configureInner(Env env, Config conf, Binder binder) throws Throwable {
        binder.bind(CypherAsgStrategyRegistrar.class)
                .to(M1CypherAsgStrategyRegistrar.class)
                .asEagerSingleton();

        binder.bind(new TypeLiteral<QueryTransformer<QueryInfo<String>, AsgQuery>>(){})
                .annotatedWith(named(transformerName))
                .to(AsgCypherTransformer.class)
                .asEagerSingleton();

        // the query-language registry, looked up by query type (BasicJsonQueryTransformerFactory)
        QueryLanguages.register(binder, CreateQueryRequestMetadata.TYPE_CYPHERQL).to(AsgCypherTransformer.class);

        binder.bindConstant().annotatedWith(named(AsgShortestPath.MAX_HOPS_KEY)).to(shortestPathMaxHops(conf));
        binder.bindConstant().annotatedWith(named(AsgVariableLength.MAX_HOPS_KEY)).to(variableLengthMaxHops(conf));
    }

    /**
     * F2.1: {@value AsgShortestPath#MAX_HOPS_KEY}, default {@value AsgShortestPath#DEFAULT_MAX_HOPS}. A value outside
     * 1..{@value AsgShortestPath#MAX_HOPS_LIMIT} stops the engine from starting.
     */
    static int shortestPathMaxHops(Config conf) {
        return maxHops(conf, AsgShortestPath.MAX_HOPS_KEY, AsgShortestPath.DEFAULT_MAX_HOPS, AsgShortestPath.MAX_HOPS_LIMIT);
    }

    /**
     * F2.2: {@value AsgVariableLength#MAX_HOPS_KEY}, default {@value AsgVariableLength#DEFAULT_MAX_HOPS}. A value
     * outside 1..{@value AsgVariableLength#MAX_HOPS_LIMIT} stops the engine from starting.
     */
    static int variableLengthMaxHops(Config conf) {
        return maxHops(conf, AsgVariableLength.MAX_HOPS_KEY, AsgVariableLength.DEFAULT_MAX_HOPS, AsgVariableLength.MAX_HOPS_LIMIT);
    }

    private static int maxHops(Config conf, String key, int defaultValue, int limit) {
        if (conf == null || !conf.hasPath(key)) return defaultValue;
        final int maxHops = conf.getInt(key);
        if (maxHops < 1 || maxHops > limit) {
            throw new IllegalArgumentException(key + " = " + maxHops + " is outside 1.." + limit);
        }
        return maxHops;
    }

}
