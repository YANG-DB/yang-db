package com.yangdb.fuse.epb.plan.statistics.configuration;

/*-
 * #%L
 * fuse-dv-epb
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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.opensearch.client.ClientFactory;
import com.yangdb.fuse.opensearch.client.OpenSearchAuth;
import com.yangdb.fuse.stat.model.configuration.StatContainer;
import com.yangdb.fuse.stat.util.StatUtil;
import com.typesafe.config.Config;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Created by benishue on 24-May-17.
 */
public class StatConfig {

    //region Ctrs
    public StatConfig(Config config) {
        this.statClusterName = config.getString("opensearch.stat.cluster.name");
        // F1b: the statistics cluster uses the same opensearch.auth.* keys as the graph cluster (F1 decision 10)
        this.statAuth = OpenSearchAuth.keys(config::hasPath, config::getString);
        this.statNodesHosts = config.getStringList("opensearch.stat.hosts");
        this.statTransportPort = config.getInt("opensearch.stat.port");
        this.statHttpPort = config.hasPath("opensearch.stat.http.port") ? config.getInt("opensearch.stat.http.port") : null;
        this.statIndexName = config.getString("opensearch.stat.index.name");
        this.statTermTypeName = config.getString("opensearch.stat.type.term.name");
        this.statStringTypeName = config.getString("opensearch.stat.type.string.name");
        this.statNumericTypeName = config.getString("opensearch.stat.type.numeric.name");
        this.statGlobalTypeName = config.getString("opensearch.stat.type.global.name");
        this.statCountFieldName = config.getString("opensearch.stat.count.field");
        this.statCardinalityFieldName = config.getString("opensearch.stat.cardinality.field");
        //Hardcoded
        this.statFieldTermName = "term" ;

        this.statFieldNumericDoubleLowerName = "lower_bound_numericDouble";
        this.statFieldNumericDoubleUpperName = "upper_bound_numericDouble";
        this.statFieldNumericLongLowerName = "lower_bound_numericLong";
        this.statFieldNumericLongUpperName = "upper_bound_numericLong";

        this.statFieldStringLowerName = "lower_bound_string";
        this.statFieldStringUpperName = "upper_bound_string";

//        OptionalComp<StatContainer> statJsonConfiguration = getStatJsonConfiguration(config.getString("opensearch.stat.configuration.file"));
//        statJsonConfiguration.ifPresent(statContainer -> this.statContainer = statContainer);
    }

    //Used only in the Pattern Builder
    public StatConfig(String statClusterName,
                      List<String> statNodesHosts,
                      int statTransportPort,
                      String statIndexName,
                      String statTermTypeName,
                      String statStringTypeName,
                      String statNumericTypeName,
                      String statGlobalTypeName,
                      String statCountFieldName,
                      String statCardinalityFieldName,
                      String statFieldTermName,
                      String statFieldNumericDoubleLowerName,
                      String statFieldNumericDoubleUpperName,
                       String statFieldNumericLongLowerName,
                       String statFieldNumericLongUpperName,
                      String statFieldStringLowerName,
                      String statFieldStringUpperName,
                      StatContainer statContainer) {
        this.statClusterName = statClusterName;
        this.statNodesHosts = statNodesHosts;
        this.statTransportPort = statTransportPort;
        this.statIndexName = statIndexName;
        this.statTermTypeName = statTermTypeName;
        this.statStringTypeName = statStringTypeName;
        this.statNumericTypeName = statNumericTypeName;
        this.statGlobalTypeName = statGlobalTypeName;
        this.statCountFieldName = statCountFieldName;
        this.statCardinalityFieldName = statCardinalityFieldName;
        this.statFieldTermName = statFieldTermName;

        this.statFieldNumericDoubleLowerName = statFieldNumericDoubleLowerName;
        this.statFieldNumericDoubleUpperName = statFieldNumericDoubleUpperName;
        this.statFieldNumericLongLowerName = statFieldNumericLongLowerName;
        this.statFieldNumericLongUpperName = statFieldNumericLongUpperName;

        this.statFieldStringLowerName = statFieldStringLowerName;
        this.statFieldStringUpperName = statFieldStringUpperName;
        this.statContainer = statContainer;
    }


    //endregion

    //region Public Methods

    //endregion

    //region Private Methods
    private Optional<StatContainer> getStatJsonConfiguration(String statJsonPath) {
        String statConfigJson = StatUtil.readJsonToString(statJsonPath);
        Optional<StatContainer> statContainer;
        try {
            statContainer = Optional.ofNullable(new ObjectMapper().readValue(statConfigJson, StatContainer.class));
        } catch (IOException e) {
            throw new RuntimeException("Failed getTo load statistics configuration\n" + e.getMessage());
        }
        return statContainer;
    }
    //endregion

    //region Getters
    /** opensearch.auth.* for the statistics client (empty: no credentials) */
    @com.fasterxml.jackson.annotation.JsonIgnore
    public java.util.Map<String, String> getStatAuth() {
        return statAuth;
    }

    public String getStatClusterName() {
        return statClusterName;
    }

    public List<String> getStatNodesHosts() {
        return statNodesHosts;
    }

    public int getStatTransportPort() {
        return statTransportPort;
    }

    /** HTTP port of the statistics cluster: opensearch.stat.http.port, else (deprecated) opensearch.stat.port - 100. */
    public int getStatHttpPort() {
        return ClientFactory.resolveHttpPort(statHttpPort, statTransportPort);
    }

    public String getStatIndexName() {
        return statIndexName;
    }

    public String getStatTermTypeName() {
        return statTermTypeName;
    }

    public String getStatStringTypeName() {
        return statStringTypeName;
    }

    public String getStatNumericTypeName() {
        return statNumericTypeName;
    }

    public String getStatGlobalTypeName() {
        return statGlobalTypeName;
    }

    public String getStatCountFieldName() {
        return statCountFieldName;
    }

    public String getStatCardinalityFieldName() {
        return statCardinalityFieldName;
    }

    public StatContainer getStatContainer() {
        return statContainer;
    }

    public String getStatFieldTermName() {
        return statFieldTermName;
    }

    public String getStatFieldStringLowerName() {
        return statFieldStringLowerName;
    }

    public String getStatFieldStringUpperName() {
        return statFieldStringUpperName;
    }

    public String getStatFieldNumericDoubleLowerName() {
        return statFieldNumericDoubleLowerName;
    }

    public String getStatFieldNumericDoubleUpperName() {
        return statFieldNumericDoubleUpperName;
    }

    public String getStatFieldNumericLongLowerName() {
        return statFieldNumericLongLowerName;
    }

    public String getStatFieldNumericLongUpperName() {
        return statFieldNumericLongUpperName;
    }

    //endregion

    //region Fields
    private String statClusterName;
    private java.util.Map<String, String> statAuth = java.util.Collections.emptyMap();
    private List<String> statNodesHosts;
    private int statTransportPort;
    private Integer statHttpPort;
    private String statIndexName;
    private String statTermTypeName;
    private String statStringTypeName;
    private String statNumericTypeName;
    private String statGlobalTypeName;
    private String statCountFieldName;
    private String statCardinalityFieldName;
    private String statFieldTermName;
    private String statFieldNumericDoubleLowerName;
    private String statFieldNumericDoubleUpperName;
    private String statFieldNumericLongLowerName;
    private String statFieldNumericLongUpperName;
    private String statFieldStringLowerName;
    private String statFieldStringUpperName;
    private StatContainer statContainer;
    //endregion
}
