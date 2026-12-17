from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset
from typing import Literal, cast






T = TypeVar("T", bound="V1Start")



@_attrs_define
class V1Start:
    """ The root of the query. 'next' is the first element matched.

        Attributes:
            type_ (Literal['Start']):
            e_num (int): Element number, unique within the query.
            next_ (int | Unset): eNum of another element. Absent, 0 or -1 means 'none' (0 is safe as a sentinel because
                nothing points at Start).
            b (int | Unset): eNum of another element. Absent, 0 or -1 means 'none' (0 is safe as a sentinel because nothing
                points at Start).
     """

    type_: Literal['Start']
    e_num: int
    next_: int | Unset = UNSET
    b: int | Unset = UNSET





    def to_dict(self) -> dict[str, Any]:
        type_ = self.type_

        e_num = self.e_num

        next_ = self.next_

        b = self.b


        field_dict: dict[str, Any] = {}

        field_dict.update({
            "type": type_,
            "eNum": e_num,
        })
        if next_ is not UNSET:
            field_dict["next"] = next_
        if b is not UNSET:
            field_dict["b"] = b

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        type_ = cast(Literal['Start'] , d.pop("type"))
        if type_ != 'Start':
            raise ValueError(f"type must match const 'Start', got '{type_}'")

        e_num = d.pop("eNum")

        next_ = d.pop("next", UNSET)

        b = d.pop("b", UNSET)

        v1_start = cls(
            type_=type_,
            e_num=e_num,
            next_=next_,
            b=b,
        )

        return v1_start

