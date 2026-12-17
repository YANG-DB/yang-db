from enum import StrEnum

class CypherQueryRequestQueryType(StrEnum):
    CONCRETE = "concrete"
    PARAMETERIZED = "parameterized"

    def __str__(self) -> str:
        return str(self.value)
