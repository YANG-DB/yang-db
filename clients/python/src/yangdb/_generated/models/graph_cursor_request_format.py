from enum import StrEnum

class GraphCursorRequestFormat(StrEnum):
    JSON = "JSON"
    XML = "XML"

    def __str__(self) -> str:
        return str(self.value)
