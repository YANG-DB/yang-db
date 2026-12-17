from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset
from typing import cast
from typing import Literal, cast






T = TypeVar("T", bound="V1ETyped")



@_attrs_define
class V1ETyped:
    """ Any entity of one ontology type.

        Attributes:
            type_ (Literal['ETyped']):
            e_num (int): Element number, unique within the query.
            e_type (str): An entity, relation or property type name from the ontology.
            e_tag (str | Unset): Name that labels this element in results; unique within the query.
            next_ (int | Unset): eNum of another element. Absent, 0 or -1 means 'none' (0 is safe as a sentinel because
                nothing points at Start).
            b (int | Unset): eNum of another element. Absent, 0 or -1 means 'none' (0 is safe as a sentinel because nothing
                points at Start).
            typed (str | Unset): Written by the engine (copy of eType / rType); ignored on input.
            parent_typed (list[str] | Unset): Written by the engine from the ontology; ignored on input.
            parent_type (list[str] | Unset): Written by the engine from the ontology; ignored on input.
     """

    type_: Literal['ETyped']
    e_num: int
    e_type: str
    e_tag: str | Unset = UNSET
    next_: int | Unset = UNSET
    b: int | Unset = UNSET
    typed: str | Unset = UNSET
    parent_typed: list[str] | Unset = UNSET
    parent_type: list[str] | Unset = UNSET





    def to_dict(self) -> dict[str, Any]:
        type_ = self.type_

        e_num = self.e_num

        e_type = self.e_type

        e_tag = self.e_tag

        next_ = self.next_

        b = self.b

        typed = self.typed

        parent_typed: list[str] | Unset = UNSET
        if not isinstance(self.parent_typed, Unset):
            parent_typed = self.parent_typed



        parent_type: list[str] | Unset = UNSET
        if not isinstance(self.parent_type, Unset):
            parent_type = self.parent_type




        field_dict: dict[str, Any] = {}

        field_dict.update({
            "type": type_,
            "eNum": e_num,
            "eType": e_type,
        })
        if e_tag is not UNSET:
            field_dict["eTag"] = e_tag
        if next_ is not UNSET:
            field_dict["next"] = next_
        if b is not UNSET:
            field_dict["b"] = b
        if typed is not UNSET:
            field_dict["typed"] = typed
        if parent_typed is not UNSET:
            field_dict["parentTyped"] = parent_typed
        if parent_type is not UNSET:
            field_dict["parentType"] = parent_type

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        type_ = cast(Literal['ETyped'] , d.pop("type"))
        if type_ != 'ETyped':
            raise ValueError(f"type must match const 'ETyped', got '{type_}'")

        e_num = d.pop("eNum")

        e_type = d.pop("eType")

        e_tag = d.pop("eTag", UNSET)

        next_ = d.pop("next", UNSET)

        b = d.pop("b", UNSET)

        typed = d.pop("typed", UNSET)

        parent_typed = cast(list[str], d.pop("parentTyped", UNSET))


        parent_type = cast(list[str], d.pop("parentType", UNSET))


        v1e_typed = cls(
            type_=type_,
            e_num=e_num,
            e_type=e_type,
            e_tag=e_tag,
            next_=next_,
            b=b,
            typed=typed,
            parent_typed=parent_typed,
            parent_type=parent_type,
        )

        return v1e_typed

