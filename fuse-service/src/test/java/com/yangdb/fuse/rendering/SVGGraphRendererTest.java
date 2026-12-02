package com.yangdb.fuse.rendering;

import org.jooby.Err;
import org.jooby.Status;
import org.junit.Assert;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * KNOWN_ISSUES A13: with Graphviz's dot command, an SVG; without it, a 503 that says what to install, on every call
 * (the first call used to fail with a 500, later ones returned an empty file).
 */
public class SVGGraphRendererTest {
    private static final String DOT = "digraph G { a -> b }";

    private static boolean dotInstalled() {
        String path = System.getenv("PATH");
        if (path == null) return false;
        for (String dir : path.split(File.pathSeparator)) {
            Path p = Paths.get(dir, "dot");
            if (Files.isExecutable(p)) return true;
        }
        return false;
    }

    @Test
    public void rendersOrSaysWhatIsMissingOnEveryCall() throws Exception {
        boolean dot = dotInstalled();
        for (int call = 0; call < 3; call++) {
            if (dot) {
                File svg = SVGGraphRenderer.render("test", DOT);
                String text = new String(Files.readAllBytes(svg.toPath()));
                Assert.assertTrue("call " + call + ": " + text, text.contains("<svg"));
                svg.delete();
            } else {
                try {
                    SVGGraphRenderer.render("test", DOT);
                    Assert.fail("call " + call + ": rendered without the dot command");
                } catch (Err e) {
                    Assert.assertEquals("call " + call, Status.SERVICE_UNAVAILABLE.value(), e.statusCode());
                    Assert.assertTrue(e.getMessage(), e.getMessage().contains("Graphviz"));
                }
            }
        }
    }
}
