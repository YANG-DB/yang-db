from enum import StrEnum

class TableQueryResultResultType(StrEnum):
    TABLE = "table"

    def __str__(self) -> str:
        return str(self.value)
