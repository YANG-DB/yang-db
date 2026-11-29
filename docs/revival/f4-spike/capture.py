"""Records the exact frames gremlin-python 3.8.2 would send, using a fake transport (no network)."""
import re, json
from gremlin_python.driver import client, serializer
from gremlin_python.driver.transport import AbstractBaseTransport
from gremlin_python.driver.driver_remote_connection import DriverRemoteConnection
from gremlin_python.process.anonymous_traversal import traversal
from gremlin_python.process.traversal import P, TextP
from gremlin_python.process.graph_traversal import __

FRAMES = []
class Recorder(AbstractBaseTransport):
    def connect(self, url, headers=None): FRAMES.append(("connect", url, headers))
    def write(self, message): FRAMES.append(("write", message)); raise StopIteration("recorded")
    def read(self): raise StopIteration
    def close(self): pass
    @property
    def closed(self): return False

def dump(title, data):
    print(f"--- {title}")
    if isinstance(data, (bytes, bytearray)):
        n = data[0]; mime = bytes(data[1:1 + n]).decode()
        body = bytes(data[1 + n:])
        if "json" in mime:
            print(f"mime={mime}\n{json.dumps(json.loads(body), indent=1)[:1800]}")
        else:
            print(f"mime={mime} {len(body)}B strings={[s.decode() for s in re.findall(rb'[ -~]{2,}', body)]}")
    else:
        print(data)

def run(title, ser, fn):
    FRAMES.clear()
    try: fn(ser)
    except Exception: pass
    for f in FRAMES:
        dump(title + (" (connect)" if f[0] == "connect" else ""), f[1] if f[0] == "write" else f[1:])

URL = "ws://yangdb:8182/gremlin"
for name, ser in [("default", None), ("GraphSON3", serializer.GraphSONSerializersV3d0())]:
    kw = {} if ser is None else {"message_serializer": ser}
    run(f"{name}: client.submit (text)", ser, lambda s: client.Client(URL, "g", transport_factory=Recorder, pool_size=1, **kw)
        .submit("g.V().hasLabel('Dragon').has('color','BLACK').out('Fire').values('name')").all().result())
    run(f"{name}: client.submit with bindings + alias", ser, lambda s: client.Client(URL, "dragons", transport_factory=Recorder, pool_size=1, **kw)
        .submit("g.V().has('name', n)", bindings={"n": "Smaug"}).all().result())
    def bc(s):
        g = traversal().with_remote(DriverRemoteConnection(URL, "g", transport_factory=Recorder, pool_size=1, **kw))
        g.V().hasLabel('Dragon').has('color', 'BLACK').out('Fire').where(__.outE('Fire').count().is_(P.gt(2))) \
         .has('name', TextP.starting_with('S')).values('name').limit(5).to_list()
    run(f"{name}: code-built traversal (bytecode)", ser, bc)
