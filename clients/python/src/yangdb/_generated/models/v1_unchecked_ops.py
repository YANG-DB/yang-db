from enum import StrEnum

class V1UncheckedOps(StrEnum):
    DISTINCT = "distinct"
    ENDS_WITH = "ends with"
    LIKE = "like"
    WITHIN = "within"

    def __str__(self) -> str:
        return str(self.value)
