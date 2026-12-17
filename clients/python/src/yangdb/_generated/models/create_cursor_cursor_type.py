from enum import StrEnum

class CreateCursorCursorType(StrEnum):
    CSV = "csv"
    FORWARDPATHS = "forwardPaths"
    GRAPH = "graph"
    PROJECTION = "projection"
    SUBGRAPH = "subgraph"

    def __str__(self) -> str:
        return str(self.value)
