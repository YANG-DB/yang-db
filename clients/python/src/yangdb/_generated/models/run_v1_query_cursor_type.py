from enum import StrEnum

class RunV1QueryCursorType(StrEnum):
    CSV = "csv"
    FORWARDPATHS = "forwardPaths"
    GRAPH = "graph"
    SUBGRAPH = "subgraph"

    def __str__(self) -> str:
        return str(self.value)
