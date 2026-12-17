from enum import StrEnum

class QueryResourceInfoTypeType2Type1(StrEnum):
    CONCRETE = "concrete"
    PARAMETERIZED = "parameterized"

    def __str__(self) -> str:
        return str(self.value)
