from enum import StrEnum

class SparqlQueryRequestStorageType(StrEnum):
    VALUE_0 = "_volatile"
    VALUE_1 = "_stored"

    def __str__(self) -> str:
        return str(self.value)
