from enum import StrEnum

class GraphCursorRequestCursorType(StrEnum):
    GRAPH = "graph"

    def __str__(self) -> str:
        return str(self.value)
