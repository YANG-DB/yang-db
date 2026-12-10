package com.yangdb.fuse.dispatcher.cursor;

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



import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.model.transport.CreatePageRequest;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.LogicalGraphCursorRequest;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;

/**
 * Created by Roman on 02/04/2017.
 */
public interface CursorFactory {

    String CURSOR_TYPE = "CursorType";

    interface Context<T> {
        T getSchemaProvider();

        OntologyProvider getOntologyProvider();

        QueryResource getQueryResource();

        CreateCursorRequest getCursorRequest();

        class Impl<T> implements Context<T> {
            //region Constructors
            public Impl(T schemaProvider,OntologyProvider ontologyProvider,QueryResource queryResource, CreateCursorRequest cursorRequest) {
                this.schemaProvider = schemaProvider;
                this.ontologyProvider = ontologyProvider;
                this.queryResource = queryResource;
                this.cursorRequest = cursorRequest;
            }
            //endregion

            //region Context Implementation
            public QueryResource getQueryResource() {
                return queryResource;
            }

            public CreateCursorRequest getCursorRequest() {
                return cursorRequest;
            }
            //endregion


            @Override
            public T getSchemaProvider() {
                return schemaProvider;
            }

            @Override
            public OntologyProvider getOntologyProvider() {
                return ontologyProvider;
            }

            private T schemaProvider;
            private OntologyProvider ontologyProvider;
            //region Fields
            private QueryResource queryResource;
            private CreateCursorRequest cursorRequest;
            //endregion
        }
    }

    Cursor createCursor(Context context);

    /**
     * resolve cursor request class name by CursorType value (an unknown name: {@link LogicalGraphCursorRequest}).
     * Q48: the cursor request classes are scanned once, not on every request: concurrent scans closed each other's
     * jar and failed the request.
     * @param cursorTypeName
     * @return
     */
    static Class<? extends CreateCursorRequest> resolve(String cursorTypeName) {
        Class<? extends CreateCursorRequest> cursorType = CursorRequestTypes.byName().get(cursorTypeName);
        return cursorType != null ? cursorType : LogicalGraphCursorRequest.class;
    }

    /**
     * generate cursor request based on given params
     * @param cursorTypeName
     * @return
     */
    static CreateCursorRequest request(String ontology,String cursorTypeName, CreatePageRequest pageRequest) throws IllegalAccessException, InvocationTargetException, InstantiationException, NoSuchMethodException {
        Class<? extends CreateCursorRequest> cursor = resolve(cursorTypeName);
        Constructor<? extends CreateCursorRequest> constructor = cursor.getConstructor();
        CreateCursorRequest request = constructor.newInstance();
        return request.with(pageRequest).with(ontology);
    }

}
