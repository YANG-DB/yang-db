from enum import StrEnum

class CsvElementElementTypeType2Type1(StrEnum):
    ENTITY = "Entity"
    PROP = "Prop"
    REL = "Rel"

    def __str__(self) -> str:
        return str(self.value)
