from enum import StrEnum

class V1WhereByConstraintJoinType(StrEnum):
    FOR_EACH = "FOR_EACH"
    FULL = "FULL"

    def __str__(self) -> str:
        return str(self.value)
