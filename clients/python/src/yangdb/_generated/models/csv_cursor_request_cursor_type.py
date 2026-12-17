from enum import StrEnum

class CsvCursorRequestCursorType(StrEnum):
    CSV = "csv"

    def __str__(self) -> str:
        return str(self.value)
