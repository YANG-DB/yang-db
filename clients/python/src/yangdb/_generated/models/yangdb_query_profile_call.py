from enum import StrEnum

class YANGDBQueryProfileCall(StrEnum):
    PAGE = "page"
    RUN = "run"

    def __str__(self) -> str:
        return str(self.value)
