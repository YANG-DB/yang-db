from enum import StrEnum

class InnerCursorRequestCursorType(StrEnum):
    INNER = "inner"

    def __str__(self) -> str:
        return str(self.value)
