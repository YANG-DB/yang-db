from enum import StrEnum

class OntologyDirectiveTypeType3Type1(StrEnum):
    CLASS = "CLASS"
    DATATYPE = "DATATYPE"
    LITERAL = "LITERAL"
    PROPERTY = "PROPERTY"
    RESOURCE = "RESOURCE"

    def __str__(self) -> str:
        return str(self.value)
