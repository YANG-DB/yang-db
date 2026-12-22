package com.yangdb.fuse.dispatcher.resource;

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

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * The size of a page's rows in bytes of JSON (UTF-8, as the REST answer writes them), measured while they are
 * serialized: serializing stops as soon as the size goes over a limit, so a large page is never written out whole
 * just to be measured.
 */
public final class PageBytes {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private PageBytes() {
    }

    /** the size of {@code data}'s JSON, or empty when it is over {@code limit} bytes or can't be serialized */
    public static OptionalLong measure(Object data, long limit) {
        if (data == null) return OptionalLong.of(0);
        final Bounded out = new Bounded(limit, null);
        try {
            MAPPER.writeValue(out, data);
            return OptionalLong.of(out.count);
        } catch (IOException e) {
            //over the limit, or rows Jackson can't write: unknown, so the page counts as over any cap
            return OptionalLong.empty();
        }
    }

    /**
     * {@code data}'s JSON, or empty when it is over {@code limit} bytes; serializing stops at the limit, so no more
     * than {@code limit} bytes are ever held
     *
     * @throws IOException when {@code data} can't be serialized for another reason
     */
    public static Optional<byte[]> serialize(ObjectMapper mapper, Object data, long limit) throws IOException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream((int) Math.min(Math.max(limit, 0), 8192));
        final Bounded out = new Bounded(limit, bytes);
        try {
            mapper.writeValue(out, data);
        } catch (IOException e) {
            if (out.over) return Optional.empty();
            throw e;
        }
        return out.over ? Optional.empty() : Optional.of(bytes.toByteArray());
    }

    /** counts the bytes written, passes them on (if a target is given), and fails once they go over the limit */
    private static final class Bounded extends OutputStream {
        private final long limit;
        private final OutputStream target;
        private long count;
        private boolean over;

        private Bounded(long limit, OutputStream target) {
            this.limit = limit;
            this.target = target;
        }

        @Override
        public void write(int b) throws IOException {
            grow(1);
            if (target != null) target.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            grow(len);
            if (target != null) target.write(b, off, len);
        }

        private void grow(int len) throws IOException {
            count += len;
            if (count > limit) {
                over = true;
                throw new IOException("over " + limit + " bytes");
            }
        }
    }
}
