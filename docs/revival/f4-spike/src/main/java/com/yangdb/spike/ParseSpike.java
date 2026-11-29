package com.yangdb.spike;

import com.yangdb.spike.gremlin.GremlinLexer;
import com.yangdb.spike.gremlin.GremlinParser;
import org.antlr.v4.runtime.*;
import org.antlr.v4.runtime.tree.ParseTree;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Parses every query in dragons.gremlin with the parser generated from Gremlin.g4 and lists the steps it uses. */
public class ParseSpike {
    public static void main(String[] args) throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(
                ParseSpike.class.getResourceAsStream("/dragons.gremlin"), StandardCharsets.UTF_8));
        Map<String, Integer> stepUse = new TreeMap<>();
        int ok = 0, bad = 0;
        for (String line; (line = in.readLine()) != null; ) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] f = line.split("\\|", 3);
            List<String> errors = new ArrayList<>();
            long t0 = System.nanoTime();
            GremlinLexer lexer = new GremlinLexer(CharStreams.fromString(f[2]));
            GremlinParser parser = new GremlinParser(new CommonTokenStream(lexer));
            BaseErrorListener l = new BaseErrorListener() {
                @Override public void syntaxError(Recognizer<?, ?> r, Object o, int line, int col, String msg, RecognitionException e) {
                    errors.add(line + ":" + (col + 1) + " " + msg);
                }
            };
            lexer.removeErrorListeners(); parser.removeErrorListeners();
            lexer.addErrorListener(l); parser.addErrorListener(l);
            ParseTree tree = parser.queryList();
            long us = (System.nanoTime() - t0) / 1000;
            Set<String> steps = new TreeSet<>();
            collect(tree, steps);
            steps.forEach(s -> stepUse.merge(s, 1, Integer::sum));
            if (errors.isEmpty()) ok++; else bad++;
            System.out.printf("%-10s %-6s %s %6dus  steps=%s%n", f[0], f[1], errors.isEmpty() ? "PARSED " : "ERROR  ", us, steps);
            errors.forEach(e -> System.out.println("           -> " + e));
        }
        System.out.println("parsed=" + ok + " errors=" + bad);
        System.out.println("step use: " + stepUse);
    }

    /** Context classes are named TraversalMethod_<step>Context / TraversalSourceSpawnMethod_<step>Context. */
    static void collect(ParseTree t, Set<String> out) {
        String n = t.getClass().getSimpleName();
        if (n.startsWith("TraversalMethod_") || n.startsWith("TraversalSourceSpawnMethod_")
                || n.startsWith("TraversalPredicate_") || n.startsWith("TraversalTerminalMethod_")) {
            out.add(n.replace("Context", ""));
        }
        for (int i = 0; i < t.getChildCount(); i++) collect(t.getChild(i), out);
    }
}
