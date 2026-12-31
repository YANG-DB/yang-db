/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package com.yangdb.fuse.client.export;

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



import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.Property;
import com.yangdb.fuse.model.results.Relationship;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Iterator;

/**
 * Writes a graph in one format. A writer of a format that only has whole graphs implements
 * {@link #writeGraph(OutputStream, Assignment)} alone; the other methods then throw UnsupportedOperationException.
 */
public interface GraphWriter {
    /**
     * Write the entire graph to a stream.
     *
     * @param outputStream the stream to write to.
     * @param g the Assignment to write to stream.
     */
    void writeGraph(final OutputStream outputStream, final Assignment g) throws IOException;

    /**
     * Write a vertex to a stream with its associated edges.  Only write edges as defined by the requested direction.
     *
     * @param outputStream the stream to write to.
     * @param v            the vertex to write.
     * @param direction    the direction of edges to write or null if no edges are to be written.
     */
    default void writeVertex(final OutputStream outputStream, final Entity v, final Rel.Direction direction) throws IOException {
        throw wholeGraphOnly();
    }

    /**
     * Write a vertex to a stream without writing its edges.
     *
     * @param outputStream the stream to write to.
     * @param v            the vertex to write.
     */
    default void writeVertex(final OutputStream outputStream, final Entity v) throws IOException {
        throw wholeGraphOnly();
    }


    /**
     * Write a list of vertices from a {@link Assignment} to a stream with its associated edges.  Only write edges as
     * defined by the requested direction.
     *
     * @param outputStream the stream to write to.
     * @param vertexIterator a traversal that returns a list of vertices.
     * @param direction the direction of edges to write or null if no edges are to be written.
     */
    default void writeVertices(final OutputStream outputStream, final Iterator<Entity> vertexIterator, final Rel.Direction direction) throws IOException {
        while (vertexIterator.hasNext()) {
            writeVertex(outputStream, vertexIterator.next(), direction);
        }
    }

    /**
     * Write a vertex to a stream without writing its edges.
     *
     * @param outputStream the stream to write to.
     * @param vertexIterator a iterator that returns a list of vertices.
     */
    public default void writeVertices(final OutputStream outputStream, final Iterator<Entity> vertexIterator) throws IOException {
        while (vertexIterator.hasNext()) {
            writeVertex(outputStream, vertexIterator.next());
        }
    }

    /**
     * Write an edge to a stream.
     *
     * @param outputStream the stream to write to.
     * @param e the edge to write.
     */
    default void writeEdge(final OutputStream outputStream, final Relationship e) throws IOException {
        throw wholeGraphOnly();
    }

    /**
     * Write a vertex property to a stream.
     *
     * @param outputStream the stream to write to.
     * @param vp the vertex property to write.
     */
    default void writeVertexProperty(final OutputStream outputStream, final Property vp) throws IOException {
        throw wholeGraphOnly();
    }

    /**
     * Write a property to a stream.
     *
     * @param outputStream the stream to write to.
     * @param p the property to write.
     */
    default void writeProperty(final OutputStream outputStream, final Property p) throws IOException {
        throw wholeGraphOnly();
    }

    /**
     * Writes an arbitrary object to the stream.
     *
     * @param outputStream the stream to write to.
     * @param object the object to write which will use the standard serializer set.
     */
    default void writeObject(final OutputStream outputStream, final Object object) throws IOException {
        throw wholeGraphOnly();
    }

    private UnsupportedOperationException wholeGraphOnly() {
        return new UnsupportedOperationException(String.format("%s only writes an entire Graph", this.getClass()));
    }

    /**
     * Largely a marker interface for builder classes that construct a {@link GraphWriter}.
     */
    interface WriterBuilder<T extends GraphWriter> {
        /**
         * Creates the {@link GraphWriter} implementation given options provided to the {@link WriterBuilder}
         * implementation.
         */
        T create();
    }
}
