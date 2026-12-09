package com.yangdb.fuse.services.appRegistrars;

/*-
 * #%L
 * fuse-service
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

import com.yangdb.fuse.dispatcher.urlSupplier.AppUrlSupplier;
import com.yangdb.fuse.model.results.TextContent;
import com.yangdb.fuse.model.transport.ExternalMetadata;
import com.yangdb.fuse.dispatcher.resource.store.ResourceOwner;
import com.yangdb.fuse.services.auth.AuthPrincipal;
import com.yangdb.fuse.services.suppliers.RequestExternalMetadataSupplier;
import org.jooby.*;
import org.slf4j.MDC;

import java.util.Optional;

public class BeforeAfterAppRegistrar implements AppRegistrar {
    //region AppRegistrar Implementation
    @Override
    public void register(Jooby app, AppUrlSupplier appUrlSupplier) {
        registerBeforeHandlers(app);
        registerAfterHandlers(app);
    }
    //endregion

    //region Private Methods
    private void registerBeforeHandlers(Jooby app) {
        app.before((req, resp) -> bindExternalMetadataSupplier(req));
        app.before((req, resp) -> {
            MDC.clear();
            //the caller the authentication filter found (F1a): kept for logs and as the owner of query documents
            req.<AuthPrincipal>ifGet(AuthPrincipal.REQUEST_KEY).ifPresent(principal -> MDC.put(ResourceOwner.MDC_KEY, principal.getName()));
        });
    }

    private void registerAfterHandlers(Jooby app) {
        app.after((req, resp, result) ->  {
            addExternalMetadataResponseHeaders(req, resp);
            return result;
        });

        app.after((req, resp, result) ->  {
            Object content = result.get();
            if(req.type().name().equals(MediaType.plain.name()) && TextContent.class.isAssignableFrom(content.getClass())){
                result.set(((TextContent)content).content());
                result.type(MediaType.plain);
            }
            return result;
        });
    }

    private void bindExternalMetadataSupplier(Request request) {
        Optional<String> id = request.header(FUSE_EXTERNAL_ID_HEADER).toOptional();
        Optional<String> operation = request.header(FUSE_EXTERNAL_OPERATION_HEADER).toOptional();

        if (id.isPresent() || operation.isPresent()) {
            request.set(RequestExternalMetadataSupplier.class,
                    new RequestExternalMetadataSupplier.Impl(
                            new ExternalMetadata(id.orElse(null), operation.orElse(null))));
        }
    }

    private void addExternalMetadataResponseHeaders(Request request, Response response) {
        Optional<String> id = request.header(FUSE_EXTERNAL_ID_HEADER).toOptional();
        Optional<String> operation = request.header(FUSE_EXTERNAL_OPERATION_HEADER).toOptional();

        id.ifPresent(id1 -> response.header(FUSE_EXTERNAL_ID_HEADER, id1));
        operation.ifPresent(operation1 -> response.header(FUSE_EXTERNAL_OPERATION_HEADER, operation1));
    }
    //endregion

    //region Fields
    private static final String FUSE_EXTERNAL_ID_HEADER = "fuse-external-id";
    private static final String FUSE_EXTERNAL_OPERATION_HEADER = "fuse-external-operation";
    //endregion
}
