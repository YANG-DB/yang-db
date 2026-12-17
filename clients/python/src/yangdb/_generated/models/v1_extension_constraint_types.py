from enum import StrEnum

class V1ExtensionConstraintTypes(StrEnum):
    INNERQUERYCONSTRAINT = "InnerQueryConstraint"
    JOINPARAMETERIZEDCONSTRAINT = "JoinParameterizedConstraint"
    OPTIONALUNARYPARAMETERIZEDCONSTRAINT = "OptionalUnaryParameterizedConstraint"
    PARAMETERIZEDCONSTRAINT = "ParameterizedConstraint"

    def __str__(self) -> str:
        return str(self.value)
