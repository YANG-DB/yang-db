package com.yangdb.fuse.opensearch.client;

/*-
 * #%L
 * fuse-opensearch-client
 * %%
 * Copyright (C) 2016 - 2026 The YangDb Graph Database Project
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

import org.opensearch.action.ActionRequest;
import org.opensearch.action.ActionRequestValidationException;
import org.opensearch.action.ActionType;
import org.opensearch.core.action.ActionResponse;
import org.opensearch.core.common.io.stream.StreamInput;
import org.opensearch.core.common.io.stream.StreamOutput;

import java.io.IOException;

/**
 * One REST call through the {@link org.opensearch.transport.client.Client}, for the APIs of OpenSearch's plugins, which
 * have no request classes here (index transforms, F51.3). Only {@link RestBridgeClient} runs it: an embedded node does not
 * know the action. The answer has the status OpenSearch gave, a 4xx or 5xx included.
 */
public final class RestCallAction extends ActionType<RestCallAction.Answer> {
    public static final RestCallAction INSTANCE = new RestCallAction();

    private RestCallAction() {
        super("yangdb:rest/call", Answer::new);
    }

    public static final class Call extends ActionRequest {
        /**
         * @param endpoint path and query string
         * @param json     the body, or null
         */
        public Call(String method, String endpoint, String json) {
            this.method = method;
            this.endpoint = endpoint;
            this.json = json;
        }

        @Override
        public ActionRequestValidationException validate() {
            return null;
        }

        final String method;
        final String endpoint;
        final String json;
    }

    public static final class Answer extends ActionResponse {
        public Answer(int status, String body) {
            this.status = status;
            this.body = body;
        }

        Answer(StreamInput in) throws IOException {
            this(in.readVInt(), in.readString());
        }

        @Override
        public void writeTo(StreamOutput out) throws IOException {
            out.writeVInt(status);
            out.writeString(body);
        }

        public int getStatus() {
            return status;
        }

        public String getBody() {
            return body;
        }

        private final int status;
        private final String body;
    }
}
