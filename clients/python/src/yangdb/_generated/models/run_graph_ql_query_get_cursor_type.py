from enum import StrEnum

class RunGraphQlQueryGetCursorType(StrEnum):
    CSV = "csv"
    FORWARDPATHS = "forwardPaths"
    GRAPH = "graph"
    SUBGRAPH = "subgraph"

    def __str__(self) -> str:
        return str(self.value)
