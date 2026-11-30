import json, sys; s=json.load(open(sys.argv[1]))
for e in s["entities"]: print("E", e["type"], e["kind"], e.get("idField",""), e.get("from",""), e.get("nestedIn",""), e.get("partition",""), e.get("properties","") if e["kind"]!="native" else len(e["properties"]), e["confidence"], "|", e["reason"])
for r in s["relations"]: print("R", r["type"], r["kind"], r["pairs"], r.get("targetIdField",""), r.get("partition",""), r.get("partition.field",""), r.get("redundant",""), r.get("symmetric",""), r["confidence"])
for n in s["notes"]: print("NOTE", n)
