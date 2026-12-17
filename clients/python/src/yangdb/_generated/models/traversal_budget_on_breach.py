from enum import StrEnum

class TraversalBudgetOnBreach(StrEnum):
    FAIL = "fail"
    TRUNCATE = "truncate"

    def __str__(self) -> str:
        return str(self.value)
