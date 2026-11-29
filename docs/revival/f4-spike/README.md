# F4.0 spike: Gremlin parsing and client requests

These are throwaway checks behind the findings in [../F4_GREMLIN.md](../F4_GREMLIN.md#f40-spike-results-2026-11-28). They are not
part of the build.

| Path | What it checks |
|---|---|
| `pom.xml`, `src/` | Parses every query in `src/main/resources/dragons.gremlin` (a Gremlin version of each Dragons playground query, plus queries that must be rejected) with a parser generated from TinkerPop's `Gremlin.g4` by ANTLR **4.13.1**, the engine's runtime. It prints the steps each query uses. |
| `capture.py` | Records the exact requests gremlin-python 3.8.2 sends, for `client.submit` and for a code-built traversal (Bytecode), in GraphBinary and GraphSON 3. It uses a fake transport, so nothing goes over the network. |
| `bytecode/` | Writes Bytecode out as Groovy text with TinkerPop 3.8.2's `GroovyTranslator`, to see whether the grammar accepts the result. Most of it parses, but the `(int)` casts don't. |

## Running it

**The parser check:**
```bash
G=src/main/antlr4/com/yangdb/spike/gremlin; mkdir -p $G
curl -sSfL -o $G/Gremlin.g4 https://raw.githubusercontent.com/apache/tinkerpop/3.8.2/gremlin-language/src/main/antlr4/Gremlin.g4
mvn -q package && java -cp target/classes:$HOME/.m2/repository/org/antlr/antlr4-runtime/4.13.1/antlr4-runtime-4.13.1.jar com.yangdb.spike.ParseSpike
```

**The request capture:**
```bash
python3 -m venv venv && ./venv/bin/pip install gremlinpython==3.8.2 && ./venv/bin/python capture.py
```

**The Bytecode check:**
```bash
cd bytecode && mvn -q package dependency:build-classpath -Dmdep.outputFile=cp.txt && java -cp target/classes:$(cat cp.txt) spike.Bc
```
