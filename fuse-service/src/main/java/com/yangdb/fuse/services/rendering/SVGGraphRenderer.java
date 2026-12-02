package com.yangdb.fuse.rendering;

/*-
 * #%L
 * fuse-service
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

import guru.nidi.graphviz.attribute.Color;
import guru.nidi.graphviz.attribute.Style;
import guru.nidi.graphviz.engine.Format;
import guru.nidi.graphviz.engine.Graphviz;
import guru.nidi.graphviz.engine.GraphvizCmdLineEngine;
import guru.nidi.graphviz.engine.GraphvizException;
import guru.nidi.graphviz.model.MutableGraph;
import guru.nidi.graphviz.parse.Parser;
import org.jooby.Err;
import org.jooby.Status;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;

/**
 * Renders the dot graphs of the visualize endpoints (ontology, query, ASG, plan, result page) as SVG, with Graphviz's
 * {@code dot} command, which the Docker image installs (KNOWN_ISSUES A13). Without it a visualize call answers 503
 * with a message saying so; before, the first call failed with a 500 ("None of the provided engines could be
 * initialized") and every later call returned 200 with an empty body.
 */
public interface SVGGraphRenderer {
    String UNAVAILABLE = "SVG rendering needs Graphviz: install it so that the 'dot' command is on the engine's PATH "
            + "(the YANG-DB Docker image has it; on Debian or Ubuntu: apt-get install graphviz; on macOS: brew install graphviz)";

    /**
     * render dot graph model into an SVG image
     * @param dotFormatGraph
     * @return the SVG file
     * @throws Err 503 when Graphviz isn't installed
     */
    static File render(String name, String dotFormatGraph) throws IOException {
        MutableGraph g = new Parser().read(dotFormatGraph);
        g.graphAttrs()
                .add(Color.WHITE.gradient(Color.WHITESMOKE).background().angle(90))
                .nodeAttrs().add(Color.LIGHTBLUE.fill())
                .nodes().forEach(node ->
                node.add(
                        Color.named(node.name().toString()),
                        Style.lineWidth(2), Style.FILLED));
        File file;
        try {
            synchronized (SVGGraphRenderer.class) {
                Graphviz.useEngine(new GraphvizCmdLineEngine());   // the dot command only: no JavaScript engine works here
                file = Graphviz.fromGraph(g).width(1200).render(Format.SVG_STANDALONE)
                        .toFile(File.createTempFile("illustrateGraph_" + name, ".svg"));
            }
        } catch (GraphvizException e) {
            // the response says what to install; Jooby would show the cause's message instead, so log it
            LoggerFactory.getLogger(SVGGraphRenderer.class).warn("SVG rendering failed: {}", e.getMessage());
            throw new Err(Status.SERVICE_UNAVAILABLE, UNAVAILABLE);
        }
        if (file.length() == 0) {   // graphviz-java writes nothing, without an error, once its engine failed to start
            file.delete();
            throw new Err(Status.SERVICE_UNAVAILABLE, UNAVAILABLE);
        }
        return file;
    }
}
