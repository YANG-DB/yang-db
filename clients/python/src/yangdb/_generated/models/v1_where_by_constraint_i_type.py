from enum import StrEnum

class V1WhereByConstraintIType(StrEnum):
    VALUE_0 = "[]"
    VALUE_1 = "[)"
    VALUE_2 = "(]"
    VALUE_3 = "()"

    def __str__(self) -> str:
        return str(self.value)
