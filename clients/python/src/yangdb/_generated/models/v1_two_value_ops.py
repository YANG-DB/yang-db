from enum import StrEnum

class V1TwoValueOps(StrEnum):
    IN_RANGE = "in range"
    NOT_IN_RANGE = "not in range"

    def __str__(self) -> str:
        return str(self.value)
