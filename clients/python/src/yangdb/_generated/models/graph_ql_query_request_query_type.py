from enum import StrEnum

class GraphQLQueryRequestQueryType(StrEnum):
    CONCRETE = "concrete"
    PARAMETERIZED = "parameterized"

    def __str__(self) -> str:
        return str(self.value)
