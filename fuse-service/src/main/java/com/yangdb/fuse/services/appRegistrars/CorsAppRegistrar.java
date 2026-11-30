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
import org.jooby.Jooby;
import org.jooby.Response;

public class CorsAppRegistrar implements AppRegistrar{
    //region AppRegistrar Implementation
    @Override
    public void register(Jooby app, AppUrlSupplier appUrlSupplier) {
        /** CORS: */
        app.use("*", (req, rsp) -> {
            headers(rsp);
            if (req.method().equalsIgnoreCase("options")) {
                rsp.end();
            }
        });
        /* Errors too (KNOWN_ISSUES A12): Jooby resets the response before its error handlers run, so a 404 for an unknown
           route or the 500 of an uncaught exception lost the headers above, and a browser page on another origin saw a
           failed request instead of the error. This handler only sets the headers and sends nothing, so the next
           handler (Jooby's default) still renders the error. */
        app.err((req, rsp, err) -> headers(rsp));
    }
    //endregion

    static void headers(Response rsp) {
        rsp.header("Access-Control-Allow-Origin", "*");
        rsp.header("Access-Control-Allow-Methods", "POST, GET, OPTIONS, DELETE, PATCH");
        rsp.header("Access-Control-Max-Age", "3600");
        rsp.header("Access-Control-Allow-Headers", "x-requested-with", "origin", "content-type", "accept");
    }
}
