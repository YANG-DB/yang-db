package com.yangdb.fuse.dispatcher.asg;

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
import com.yangdb.fuse.dispatcher.asg.builder.BNextFactory;
import com.yangdb.fuse.dispatcher.asg.builder.NextEbaseFactory;
import com.yangdb.fuse.dispatcher.query.QueryTransformer;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.query.*;
import javaslang.collection.Stream;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Created by Roman on 12/15/2017.
 */
public class QueryToAsgTransformer implements QueryTransformer<Query, AsgQuery> {
    //region Constructors
    @Inject
    public QueryToAsgTransformer() {
        this.nextFactory = new NextEbaseFactory();
        this.bellowFactory = new BNextFactory();
    }
    //endregion

    //region QueryTransformer Implementation
    @Override
    public AsgQuery transform(Query query) {
        if(query==null)
            throw new IllegalArgumentException("Query was null - probably serialization from input failed");

        Map<Integer, EBase> queryElements = new HashMap<>();
        Stream.ofAll(query.getElements()).forEach(eBase -> queryElements.put(eBase.geteNum(), eBase));

        //Working with the first element
        Start start = (Start) queryElements.get(0);

        //Building the root of the AsgQuery (i.e., start Ebase)
        AsgEBase asgEBaseStart = AsgEBase.Builder.get()
                .withEBase(start).build();

        //per call: the transformer is bound as a singleton, so it must not keep the elements of a query
        Map<Integer, AsgEBase<? extends EBase>> queryAsgElements = new HashMap<>();
        queryAsgElements.put(asgEBaseStart.geteNum(),asgEBaseStart);
        buildSubGraphRec(asgEBaseStart, queryElements, queryAsgElements, new java.util.LinkedHashSet<>());

        AsgQuery.AsgQueryBuilder builder = AsgQuery.AsgQueryBuilder.anAsgQuery()
                .withName(query.getName())
                .withOnt(query.getOnt())
                .withOrigin(query)
                .withStart(asgEBaseStart)
                .withProjectedFields(query.getProjectedFields())
                .withElements(new ArrayList<>(queryAsgElements.values()));

        if(query instanceof ParameterizedQuery) {
            builder.withParams(((ParameterizedQuery) query).getParams());
        }
        return builder.build();
    }
    //endregion

    //region Private Methods
    /** Q20: the message of a query whose {@code next} (or {@code b}) leads back to an element on its own path */
    public static final String CYCLE = "Ontology Contains Cycle";

    /**
     * Q20: a V1 query must not lead back to an element already on its path (docs/spec/v1/rules.md rule 3). Building
     * such a query recursed until {@code StackOverflowError}, before any validator could report the cycle.
     *
     * @param path the eNums from the start to the current element
     */
    static IllegalArgumentException cycle(java.util.Collection<Integer> path, int eNum) {
        StringBuilder chain = new StringBuilder();
        path.forEach(n -> chain.append(n).append(" -> "));
        return new IllegalArgumentException(CYCLE + ": element " + eNum + " is reached again on the path "
                + chain + eNum + "; to match a pattern that comes back to an entity, give each entity one tag "
                + "instead of pointing back to an earlier element");
    }

    private void buildSubGraphRec(AsgEBase asgEBaseCurrent, Map<Integer, EBase> queryElements,
                                  Map<Integer, AsgEBase<? extends EBase>> queryAsgElements,
                                  java.util.LinkedHashSet<Integer> path) {
        EBase eBaseCurrent = asgEBaseCurrent.geteBase();
        if (!path.add(eBaseCurrent.geteNum())) throw cycle(path, eBaseCurrent.geteNum());

        Stream.ofAll(nextFactory.supplyNext(eBaseCurrent))
                .filter(b -> queryElements.get(b) != null)
                .forEach(eNum -> {
                    EBase eBaseNext = queryElements.get(eNum);
                    AsgEBase asgEBaseNext = AsgEBase.Builder.get()
                            .withEBase(eBaseNext)
                            .build();
                    queryAsgElements.put(eNum,asgEBaseNext);
                    asgEBaseCurrent.addNextChild(asgEBaseNext);

                    buildSubGraphRec(asgEBaseNext, queryElements, queryAsgElements, path);
                });


        Stream.ofAll(bellowFactory.supplyBellow(eBaseCurrent))
                .filter(b -> queryElements.get(b) != null)
                .forEach(
                eNum -> {
                    EBase eBaseB = queryElements.get(eNum);
                    AsgEBase asgEBaseB = AsgEBase.Builder.get()
                            .withEBase(eBaseB)
                            .build();

                    queryAsgElements.put(eNum,asgEBaseB);
                    asgEBaseCurrent.addBChild(asgEBaseB);
                    buildSubGraphRec(asgEBaseB, queryElements, queryAsgElements, path);
                }
        );
        path.remove(eBaseCurrent.geteNum());
    }
    //endregion

    //region Fields
    private final NextFactory nextFactory;
    private final BellowFactory bellowFactory;

    //endregion

}
