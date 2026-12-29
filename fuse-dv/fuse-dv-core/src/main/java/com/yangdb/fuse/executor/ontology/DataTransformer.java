package com.yangdb.fuse.executor.ontology;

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

import com.yangdb.fuse.executor.ontology.schema.load.GraphDataLoader;
import com.yangdb.fuse.model.GlobalConstants;

import java.text.SimpleDateFormat;
import java.util.TimeZone;

public interface DataTransformer<T,G> {
    T transform(G data, GraphDataLoader.Directive directive);

    class Utils {
        public static final String INDEX = "Index";
        public static final String TYPE = "type";
        /** one per thread: a format shared by requests in parallel gives wrong dates (KNOWN_ISSUES Q107) */
        //todo load the pattern from the application.conf ${assembly}.storage_dateFormat
        public static final ThreadLocal<SimpleDateFormat> sdf = ThreadLocal.withInitial(() -> {
            SimpleDateFormat format = new SimpleDateFormat(GlobalConstants.DEFAULT_DATE_FORMAT);
            format.setTimeZone(TimeZone.getTimeZone("UTC"));
            return format;
        });


    }
}
