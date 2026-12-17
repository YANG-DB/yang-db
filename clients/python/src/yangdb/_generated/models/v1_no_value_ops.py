from enum import StrEnum

class V1NoValueOps(StrEnum):
    EMPTY = "empty"
    NOT_EMPTY = "not empty"

    def __str__(self) -> str:
        return str(self.value)
