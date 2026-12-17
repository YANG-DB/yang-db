from enum import StrEnum

class BasicCursorRequestCursorType(StrEnum):
    COUNT = "count"
    FORWARDPATHS = "forwardPaths"
    HIERARCHYFLATTEN = "hierarchyFlatten"
    PATHS = "paths"

    def __str__(self) -> str:
        return str(self.value)
