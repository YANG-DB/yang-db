from enum import StrEnum

class FindPathsCursorRequestCursorType(StrEnum):
    FINDPATHS = "findPaths"

    def __str__(self) -> str:
        return str(self.value)
