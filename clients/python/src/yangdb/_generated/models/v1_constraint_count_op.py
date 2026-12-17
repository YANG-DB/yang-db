from enum import StrEnum

class V1ConstraintCountOp(StrEnum):
    EQ = "eq"
    GE = "ge"
    GT = "gt"
    LE = "le"
    LT = "lt"
    NE = "ne"
    WITHIN = "within"

    def __str__(self) -> str:
        return str(self.value)
