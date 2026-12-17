from enum import StrEnum

class SparqlQueryRequestQueryType(StrEnum):
    CONCRETE = "concrete"
    PARAMETERIZED = "parameterized"

    def __str__(self) -> str:
        return str(self.value)
