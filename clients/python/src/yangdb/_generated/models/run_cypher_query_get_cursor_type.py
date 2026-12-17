from enum import StrEnum

class RunCypherQueryGetCursorType(StrEnum):
    COUNT = "count"
    CSV = "csv"
    FORWARDPATHS = "forwardPaths"
    GRAPH = "graph"
    PROJECTION = "projection"
    SUBGRAPH = "subgraph"

    def __str__(self) -> str:
        return str(self.value)
