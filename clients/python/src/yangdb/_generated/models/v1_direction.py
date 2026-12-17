from enum import StrEnum

class V1Direction(StrEnum):
    L = "L"
    R = "R"
    RL = "RL"

    def __str__(self) -> str:
        return str(self.value)
