from enum import StrEnum

class QueryRequestQueryType(StrEnum):
    CONCRETE = "concrete"
    PARAMETERIZED = "parameterized"

    def __str__(self) -> str:
        return str(self.value)
