from enum import StrEnum

class CursorRequestBaseInclude(StrEnum):
    ALL = "all"
    ENTITIES = "entities"
    RELATIONSHIPS = "relationships"

    def __str__(self) -> str:
        return str(self.value)
