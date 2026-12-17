from enum import StrEnum

class V1ExtensionElementTypes(StrEnum):
    AGG = "Agg"
    CALCULATEDEPROP = "CalculatedEProp"
    COUNTCOMP = "CountComp"
    EAGG = "EAgg"
    ECOMB = "EComb"
    FUNCTIONEPROP = "FunctionEProp"
    FUNCTIONRELPROP = "FunctionRelProp"
    HQUANT = "HQuant"
    RCOMB = "RComb"
    REDUNDANTRELPROP = "RedundantRelProp"
    REDUNDANTSELECTIONRELPROP = "RedundantSelectionRelProp"
    SCHEMATICEPROP = "SchematicEProp"
    SCHEMATICRANKEDEPROP = "SchematicRankedEProp"
    SCOREEPROP = "ScoreEProp"
    TYPEDENDPATTERN = "TypedEndPattern"
    UNTYPEDENDPATTERN = "UnTypedEndPattern"

    def __str__(self) -> str:
        return str(self.value)
