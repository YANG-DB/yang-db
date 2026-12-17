from enum import StrEnum

class ProjectionCursorRequestCursorType(StrEnum):
    PROJECTION = "projection"

    def __str__(self) -> str:
        return str(self.value)
