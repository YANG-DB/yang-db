from enum import StrEnum

class NeighbourhoodCursorRequestCursorType(StrEnum):
    NEIGHBOURHOOD = "neighbourhood"

    def __str__(self) -> str:
        return str(self.value)
