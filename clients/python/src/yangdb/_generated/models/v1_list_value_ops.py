from enum import StrEnum

class V1ListValueOps(StrEnum):
    IN_SET = "in set"
    LIKE_ANY = "like any"
    NOT_IN_SET = "not in set"

    def __str__(self) -> str:
        return str(self.value)
