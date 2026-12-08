package com.yangdb.fuse.executor.ontology.schema.load;

/*-
 * #%L
 * fuse-dv-core
 * %%
 * Copyright (C) 2016 - 2021 The YangDb Graph Database Project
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
import com.yangdb.fuse.executor.ExecutorModule;
import org.opensearch.transport.client.Client;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bound as an eager singleton: at service start, restores the settings of any index left in the load profile by a load
 * that never finished (see {@link LoadProfile}). It never fails the start.
 */
public class LoadProfileRecovery {
    private static final Logger logger = LoggerFactory.getLogger(LoadProfileRecovery.class);

    @Inject
    public LoadProfileRecovery(@Named(ExecutorModule.globalClient) Client client, com.yangdb.fuse.executor.ontology.schema.RawSchema schema) {
        try {
            LoadProfile.recover(new ClientIndexOps(client), schema.indices());
        } catch (Throwable e) {
            logger.warn("load profile recovery skipped: {}", e.toString());
        }
    }
}
