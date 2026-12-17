from enum import StrEnum

class CreateCursorRequestCursorType(StrEnum):
    COUNT = "count"
    CSV = "csv"
    FINDPATHS = "findPaths"
    FORWARDPATHS = "forwardPaths"
    GRAPH = "graph"
    GRAPHHIERARCHY = "graphHierarchy"
    HIERARCHYFLATTEN = "hierarchyFlatten"
    INNER = "inner"
    LOGICALGRAPHCURSORREQUEST = "LogicalGraphCursorRequest"
    NEIGHBOURHOOD = "neighbourhood"
    PATHS = "paths"
    PROJECTION = "projection"
    SUBGRAPH = "subgraph"

    def __str__(self) -> str:
        return str(self.value)
