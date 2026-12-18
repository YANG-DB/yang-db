package com.yangdb.fuse.mcp;

/*-
 * #%L
 * fuse-mcp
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

import java.io.IOException;

/** YANG-DB answered with an error status; the message carries the status and the service's own message. */
public class YangDbApiException extends IOException {
    private final int status;

    public YangDbApiException(int status, String body) {
        super("YANG-DB answered HTTP " + status + ": " + body);
        this.status = status;
    }

    /** the service's message unchanged, then a hint on what to write instead */
    public YangDbApiException(int status, String body, String hint) {
        super("YANG-DB answered HTTP " + status + ": " + body + (hint == null || hint.isEmpty() ? "" : "\nHint: " + hint));
        this.status = status;
    }

    public int getStatus() {
        return status;
    }
}
