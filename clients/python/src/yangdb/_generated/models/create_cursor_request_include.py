from enum import StrEnum

class CreateCursorRequestInclude(StrEnum):
    ALL = "all"
    ENTITIES = "entities"
    RELATIONSHIPS = "relationships"

    def __str__(self) -> str:
        return str(self.value)
