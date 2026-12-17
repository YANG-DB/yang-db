from enum import StrEnum

class V1ProjectionType(StrEnum):
    CALCULATEDFIELD = "CalculatedField"
    IDENTITY = "Identity"

    def __str__(self) -> str:
        return str(self.value)
