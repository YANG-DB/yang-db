from enum import StrEnum

class SubgraphCursorRequestCursorType(StrEnum):
    SUBGRAPH = "subgraph"

    def __str__(self) -> str:
        return str(self.value)
