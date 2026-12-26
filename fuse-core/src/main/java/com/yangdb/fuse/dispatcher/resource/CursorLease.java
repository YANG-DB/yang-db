package com.yangdb.fuse.dispatcher.resource;

/*-
 * #%L
 * fuse-core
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
/**
 * F35.3b: this engine task's hold on a saved cursor, as it last wrote or read the cursor's document. The document says
 * which task holds the cursor and when it was last heard of; every write of the holder is conditional on the document
 * being the one it last saw ({@code seqNo}, {@code primaryTerm}), so two tasks can't both hold a cursor.
 */
public final class CursorLease {
    private final long seqNo;
    private final long primaryTerm;
    private final long heartbeat;
    private final long millisLeft;

    /** @param millisLeft how long another task still holds the cursor; 0 when this task holds it or may take it */
    public CursorLease(long seqNo, long primaryTerm, long heartbeat, long millisLeft) {
        this.seqNo = seqNo;
        this.primaryTerm = primaryTerm;
        this.heartbeat = heartbeat;
        this.millisLeft = millisLeft;
    }

    public long getSeqNo() {
        return seqNo;
    }

    public long getPrimaryTerm() {
        return primaryTerm;
    }

    /** when the holder was last heard of (epoch millis) */
    public long getHeartbeat() {
        return heartbeat;
    }

    public long getMillisLeft() {
        return millisLeft;
    }
}
