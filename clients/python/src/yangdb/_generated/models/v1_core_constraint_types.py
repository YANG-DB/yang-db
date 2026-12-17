from enum import StrEnum

class V1CoreConstraintTypes(StrEnum):
    CONSTRAINT = "Constraint"
    WHEREBYCONSTRAINT = "WhereByConstraint"

    def __str__(self) -> str:
        return str(self.value)
