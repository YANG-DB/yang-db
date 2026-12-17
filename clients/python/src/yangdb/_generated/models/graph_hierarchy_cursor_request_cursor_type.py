from enum import StrEnum

class GraphHierarchyCursorRequestCursorType(StrEnum):
    GRAPHHIERARCHY = "graphHierarchy"
    LOGICALGRAPHCURSORREQUEST = "LogicalGraphCursorRequest"

    def __str__(self) -> str:
        return str(self.value)
