from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset
from typing import Literal, cast






T = TypeVar("T", bound="V1OptionalComp")



@_attrs_define
class V1OptionalComp:
    """ Marks the branch starting at 'next' as optional (an outer join): entities match whether or not the branch does.

        Attributes:
            type_ (Literal['OptionalComp']):
            e_num (int): Element number, unique within the query.
            next_ (int): eNum of another element. Absent, 0 or -1 means 'none' (0 is safe as a sentinel because nothing
                points at Start).
            q_type (Literal['some'] | Unset): Always 'some'; written by the engine, ignored on input.
     """

    type_: Literal['OptionalComp']
    e_num: int
    next_: int
    q_type: Literal['some'] | Unset = UNSET





    def to_dict(self) -> dict[str, Any]:
        type_ = self.type_

        e_num = self.e_num

        next_ = self.next_

        q_type = self.q_type


        field_dict: dict[str, Any] = {}

        field_dict.update({
            "type": type_,
            "eNum": e_num,
            "next": next_,
        })
        if q_type is not UNSET:
            field_dict["qType"] = q_type

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        type_ = cast(Literal['OptionalComp'] , d.pop("type"))
        if type_ != 'OptionalComp':
            raise ValueError(f"type must match const 'OptionalComp', got '{type_}'")

        e_num = d.pop("eNum")

        next_ = d.pop("next")

        q_type = cast(Literal['some'] | Unset , d.pop("qType", UNSET))
        if q_type != 'some'and not isinstance(q_type, Unset):
            raise ValueError(f"qType must match const 'some', got '{q_type}'")

        v1_optional_comp = cls(
            type_=type_,
            e_num=e_num,
            next_=next_,
            q_type=q_type,
        )

        return v1_optional_comp

