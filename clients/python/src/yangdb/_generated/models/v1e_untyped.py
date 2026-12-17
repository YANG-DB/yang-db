from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset
from typing import cast
from typing import Literal, cast






T = TypeVar("T", bound="V1EUntyped")



@_attrs_define
class V1EUntyped:
    """ An entity of any type in vTypes (any type when vTypes is empty or absent) and of no type in nvTypes.

        Attributes:
            type_ (Literal['EUntyped']):
            e_num (int): Element number, unique within the query.
            e_tag (str | Unset): Name that labels this element in results; unique within the query.
            v_types (list[str] | Unset):
            nv_types (list[str] | Unset):
            next_ (int | Unset): eNum of another element. Absent, 0 or -1 means 'none' (0 is safe as a sentinel because
                nothing points at Start).
            b (int | Unset): eNum of another element. Absent, 0 or -1 means 'none' (0 is safe as a sentinel because nothing
                points at Start).
     """

    type_: Literal['EUntyped']
    e_num: int
    e_tag: str | Unset = UNSET
    v_types: list[str] | Unset = UNSET
    nv_types: list[str] | Unset = UNSET
    next_: int | Unset = UNSET
    b: int | Unset = UNSET





    def to_dict(self) -> dict[str, Any]:
        type_ = self.type_

        e_num = self.e_num

        e_tag = self.e_tag

        v_types: list[str] | Unset = UNSET
        if not isinstance(self.v_types, Unset):
            v_types = self.v_types



        nv_types: list[str] | Unset = UNSET
        if not isinstance(self.nv_types, Unset):
            nv_types = self.nv_types



        next_ = self.next_

        b = self.b


        field_dict: dict[str, Any] = {}

        field_dict.update({
            "type": type_,
            "eNum": e_num,
        })
        if e_tag is not UNSET:
            field_dict["eTag"] = e_tag
        if v_types is not UNSET:
            field_dict["vTypes"] = v_types
        if nv_types is not UNSET:
            field_dict["nvTypes"] = nv_types
        if next_ is not UNSET:
            field_dict["next"] = next_
        if b is not UNSET:
            field_dict["b"] = b

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        type_ = cast(Literal['EUntyped'] , d.pop("type"))
        if type_ != 'EUntyped':
            raise ValueError(f"type must match const 'EUntyped', got '{type_}'")

        e_num = d.pop("eNum")

        e_tag = d.pop("eTag", UNSET)

        v_types = cast(list[str], d.pop("vTypes", UNSET))


        nv_types = cast(list[str], d.pop("nvTypes", UNSET))


        next_ = d.pop("next", UNSET)

        b = d.pop("b", UNSET)

        v1e_untyped = cls(
            type_=type_,
            e_num=e_num,
            e_tag=e_tag,
            v_types=v_types,
            nv_types=nv_types,
            next_=next_,
            b=b,
        )

        return v1e_untyped

