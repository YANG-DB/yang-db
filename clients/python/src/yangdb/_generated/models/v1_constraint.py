from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.v1_constraint_count_op import V1ConstraintCountOp
from ..models.v1_constraint_i_type import V1ConstraintIType
from ..models.v1_list_value_ops import V1ListValueOps
from ..models.v1_no_value_ops import V1NoValueOps
from ..models.v1_single_value_ops import V1SingleValueOps
from ..models.v1_two_value_ops import V1TwoValueOps
from ..models.v1_unchecked_ops import V1UncheckedOps
from ..types import UNSET, Unset
from typing import cast
from typing import Literal, cast






T = TypeVar("T", bound="V1Constraint")



@_attrs_define
class V1Constraint:
    """ op applied to the property value and expr. The 'type' field is required: the engine rejects a constraint without it.

        Attributes:
            type_ (Literal['Constraint']):
            op (V1ListValueOps | V1NoValueOps | V1SingleValueOps | V1TwoValueOps | V1UncheckedOps):
            expr (Any | Unset): The value to compare with. Its JSON type should match the property's ontology type: string,
                number, boolean, or a date as an ISO-8601 string.
            i_type (V1ConstraintIType | Unset): For 'in range' / 'not in range': '[' or ']' includes that end of the range,
                '(' or ')' excludes it. Default: V1ConstraintIType.VALUE_0.
            count_op (V1ConstraintCountOp | Unset): Extension: comparison for aggregation (count) constraints.
     """

    type_: Literal['Constraint']
    op: V1ListValueOps | V1NoValueOps | V1SingleValueOps | V1TwoValueOps | V1UncheckedOps
    expr: Any | Unset = UNSET
    i_type: V1ConstraintIType | Unset = V1ConstraintIType.VALUE_0
    count_op: V1ConstraintCountOp | Unset = UNSET





    def to_dict(self) -> dict[str, Any]:
        type_ = self.type_

        op: str
        if isinstance(self.op, V1NoValueOps):
            op = self.op.value
        elif isinstance(self.op, V1SingleValueOps):
            op = self.op.value
        elif isinstance(self.op, V1TwoValueOps):
            op = self.op.value
        elif isinstance(self.op, V1ListValueOps):
            op = self.op.value
        else:
            op = self.op.value


        expr = self.expr

        i_type: str | Unset = UNSET
        if not isinstance(self.i_type, Unset):
            i_type = self.i_type.value


        count_op: str | Unset = UNSET
        if not isinstance(self.count_op, Unset):
            count_op = self.count_op.value



        field_dict: dict[str, Any] = {}

        field_dict.update({
            "type": type_,
            "op": op,
        })
        if expr is not UNSET:
            field_dict["expr"] = expr
        if i_type is not UNSET:
            field_dict["iType"] = i_type
        if count_op is not UNSET:
            field_dict["countOp"] = count_op

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        type_ = cast(Literal['Constraint'] , d.pop("type"))
        if type_ != 'Constraint':
            raise ValueError(f"type must match const 'Constraint', got '{type_}'")

        def _parse_op(data: object) -> V1ListValueOps | V1NoValueOps | V1SingleValueOps | V1TwoValueOps | V1UncheckedOps:
            try:
                if not isinstance(data, str):
                    raise TypeError()
                componentsschemas_v1_op_type_0 = V1NoValueOps(data)



                return componentsschemas_v1_op_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            try:
                if not isinstance(data, str):
                    raise TypeError()
                componentsschemas_v1_op_type_1 = V1SingleValueOps(data)



                return componentsschemas_v1_op_type_1
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            try:
                if not isinstance(data, str):
                    raise TypeError()
                componentsschemas_v1_op_type_2 = V1TwoValueOps(data)



                return componentsschemas_v1_op_type_2
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            try:
                if not isinstance(data, str):
                    raise TypeError()
                componentsschemas_v1_op_type_3 = V1ListValueOps(data)



                return componentsschemas_v1_op_type_3
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, str):
                raise TypeError()
            componentsschemas_v1_op_type_4 = V1UncheckedOps(data)



            return componentsschemas_v1_op_type_4

        op = _parse_op(d.pop("op"))


        expr = d.pop("expr", UNSET)

        _i_type = d.pop("iType", UNSET)
        i_type: V1ConstraintIType | Unset
        if isinstance(_i_type,  Unset):
            i_type = UNSET
        else:
            i_type = V1ConstraintIType(_i_type)




        _count_op = d.pop("countOp", UNSET)
        count_op: V1ConstraintCountOp | Unset
        if isinstance(_count_op,  Unset):
            count_op = UNSET
        else:
            count_op = V1ConstraintCountOp(_count_op)




        v1_constraint = cls(
            type_=type_,
            op=op,
            expr=expr,
            i_type=i_type,
            count_op=count_op,
        )

        return v1_constraint

