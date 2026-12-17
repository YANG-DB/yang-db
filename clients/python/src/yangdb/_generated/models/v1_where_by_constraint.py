from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.v1_list_value_ops import V1ListValueOps
from ..models.v1_no_value_ops import V1NoValueOps
from ..models.v1_single_value_ops import V1SingleValueOps
from ..models.v1_two_value_ops import V1TwoValueOps
from ..models.v1_unchecked_ops import V1UncheckedOps
from ..models.v1_where_by_constraint_i_type import V1WhereByConstraintIType
from ..models.v1_where_by_constraint_join_type import V1WhereByConstraintJoinType
from ..types import UNSET, Unset
from typing import cast
from typing import Literal, cast






T = TypeVar("T", bound="V1WhereByConstraint")



@_attrs_define
class V1WhereByConstraint:
    """ Compares the property with another entity's property. The engine runs the path up to the entity tagged tagEntity as
    a separate inner query and collects its projectedField values. FOR_EACH keeps a match when 'op' holds for at least
    one collected value; FULL keeps it when 'op' holds for every value. expr is optional: an expression containing $val
    is evaluated (Aviator) with each collected value in place of $val, not checked live.

        Attributes:
            type_ (Literal['WhereByConstraint']):
            op (V1ListValueOps | V1NoValueOps | V1SingleValueOps | V1TwoValueOps | V1UncheckedOps):
            tag_entity (str): eTag of the entity whose property is compared.
            projected_field (str): An entity, relation or property type name from the ontology.
            join_type (V1WhereByConstraintJoinType): Required: without it the engine fails to run the query (KNOWN_ISSUES
                Q17).
            expr (Any | Unset):
            i_type (V1WhereByConstraintIType | Unset):
     """

    type_: Literal['WhereByConstraint']
    op: V1ListValueOps | V1NoValueOps | V1SingleValueOps | V1TwoValueOps | V1UncheckedOps
    tag_entity: str
    projected_field: str
    join_type: V1WhereByConstraintJoinType
    expr: Any | Unset = UNSET
    i_type: V1WhereByConstraintIType | Unset = UNSET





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


        tag_entity = self.tag_entity

        projected_field = self.projected_field

        join_type = self.join_type.value

        expr = self.expr

        i_type: str | Unset = UNSET
        if not isinstance(self.i_type, Unset):
            i_type = self.i_type.value



        field_dict: dict[str, Any] = {}

        field_dict.update({
            "type": type_,
            "op": op,
            "tagEntity": tag_entity,
            "projectedField": projected_field,
            "joinType": join_type,
        })
        if expr is not UNSET:
            field_dict["expr"] = expr
        if i_type is not UNSET:
            field_dict["iType"] = i_type

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        type_ = cast(Literal['WhereByConstraint'] , d.pop("type"))
        if type_ != 'WhereByConstraint':
            raise ValueError(f"type must match const 'WhereByConstraint', got '{type_}'")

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


        tag_entity = d.pop("tagEntity")

        projected_field = d.pop("projectedField")

        join_type = V1WhereByConstraintJoinType(d.pop("joinType"))




        expr = d.pop("expr", UNSET)

        _i_type = d.pop("iType", UNSET)
        i_type: V1WhereByConstraintIType | Unset
        if isinstance(_i_type,  Unset):
            i_type = UNSET
        else:
            i_type = V1WhereByConstraintIType(_i_type)




        v1_where_by_constraint = cls(
            type_=type_,
            op=op,
            tag_entity=tag_entity,
            projected_field=projected_field,
            join_type=join_type,
            expr=expr,
            i_type=i_type,
        )

        return v1_where_by_constraint

