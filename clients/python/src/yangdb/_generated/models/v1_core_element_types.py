from enum import StrEnum

class V1CoreElementTypes(StrEnum):
    ECONCRETE = "EConcrete"
    EPROP = "EProp"
    EPROPGROUP = "EPropGroup"
    ETYPED = "ETyped"
    EUNTYPED = "EUntyped"
    OPTIONALCOMP = "OptionalComp"
    QUANT1 = "Quant1"
    REL = "Rel"
    RELPATTERN = "RelPattern"
    RELPROP = "RelProp"
    RELPROPGROUP = "RelPropGroup"
    RELUNTYPED = "RelUntyped"
    START = "Start"

    def __str__(self) -> str:
        return str(self.value)
