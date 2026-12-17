from enum import StrEnum

class V1QuantType(StrEnum):
    ALL = "all"
    EQ = "eq"
    GE = "ge"
    GT = "gt"
    NEQ = "neq"
    NONE = "none"
    NOTALL = "notAll"
    RANGE = "range"
    SOME = "some"

    def __str__(self) -> str:
        return str(self.value)
