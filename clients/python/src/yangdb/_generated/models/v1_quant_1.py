from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.v1_quant_type import V1QuantType
from ..types import UNSET, Unset
from typing import cast
from typing import Literal, cast






T = TypeVar("T", bound="V1Quant1")



@_attrs_define
class V1Quant1:
    """ Branches the query: every eNum in 'next' starts a branch (a property, a property group, a relation, or a nested
    quantifier) hanging off the preceding entity. qType says how the branches combine.

        Attributes:
            type_ (Literal['Quant1']):
            e_num (int): Element number, unique within the query.
            q_type (V1QuantType): How the branches of a quantifier combine: all = AND, some = OR.
            next_ (list[int] | Unset): eNums of the branches that follow.
            b (int | Unset): eNum of another element. Absent, 0 or -1 means 'none' (0 is safe as a sentinel because nothing
                points at Start).
     """

    type_: Literal['Quant1']
    e_num: int
    q_type: V1QuantType
    next_: list[int] | Unset = UNSET
    b: int | Unset = UNSET





    def to_dict(self) -> dict[str, Any]:
        type_ = self.type_

        e_num = self.e_num

        q_type = self.q_type.value

        next_: list[int] | Unset = UNSET
        if not isinstance(self.next_, Unset):
            next_ = self.next_



        b = self.b


        field_dict: dict[str, Any] = {}

        field_dict.update({
            "type": type_,
            "eNum": e_num,
            "qType": q_type,
        })
        if next_ is not UNSET:
            field_dict["next"] = next_
        if b is not UNSET:
            field_dict["b"] = b

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        type_ = cast(Literal['Quant1'] , d.pop("type"))
        if type_ != 'Quant1':
            raise ValueError(f"type must match const 'Quant1', got '{type_}'")

        e_num = d.pop("eNum")

        q_type = V1QuantType(d.pop("qType"))




        next_ = cast(list[int], d.pop("next", UNSET))


        b = d.pop("b", UNSET)

        v1_quant_1 = cls(
            type_=type_,
            e_num=e_num,
            q_type=q_type,
            next_=next_,
            b=b,
        )

        return v1_quant_1

