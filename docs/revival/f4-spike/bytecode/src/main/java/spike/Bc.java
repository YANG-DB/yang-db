package spike;
import org.apache.tinkerpop.gremlin.process.traversal.*;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.*;
import org.apache.tinkerpop.gremlin.process.traversal.translator.GroovyTranslator;
import org.apache.tinkerpop.gremlin.structure.T;
import org.apache.tinkerpop.gremlin.structure.util.empty.EmptyGraph;
import static org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__.*;
public class Bc {
    public static void main(String[] a) {
        GraphTraversalSource g = EmptyGraph.instance().traversal();
        GroovyTranslator t = GroovyTranslator.of("g");
        Traversal<?, ?>[] ts = {
            g.V().hasLabel("Dragon").has("color", "BLACK").out("Fire").where(outE("Fire").count().is(P.gt(2))).has("name", TextP.startingWith("S")).values("name").limit(5),
            g.V().hasLabel("Person").as("p1").bothE("Know").as("k").otherV().has("gender", P.within("FEMALE", "MALE")).as("p2").select("p1", "k", "p2"),
            g.V().has("funds", P.between(1, 100L)).has("temperature", P.gt(600.5)).count(),
            g.V().match(as("a").out("Fire").as("b"), as("b").has("color", "RED")).select("a", "b"),
            g.V().hasLabel("Dragon").order().by("name", Order.desc).range(0, 10).valueMap(),
            g.V().has(T.label, "Dragon").group().by(T.label).by(count()),
        };
        for (Traversal<?, ?> x : ts) System.out.println(t.translate(x.asAdmin().getBytecode()).getScript());
    }
}
