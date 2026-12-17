from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset
from typing import cast
from typing import Literal, cast






T = TypeVar("T", bound="V1EConcrete")



@_attrs_define
class V1EConcrete:
    """ One specific entity, by id.

        Attributes:
            type_ (Literal['EConcrete']):
            e_num (int): Element number, unique within the query.
            e_type (str): An entity, relation or property type name from the ontology.
            e_id (str): The entity's id.
            e_tag (str | Unset): Name that labels this element in results; unique within the query.
            e_name (str | Unset): Display name; not used for matching.
            next_ (int | Unset): eNum of another element. Absent, 0 or -1 means 'none' (0 is safe as a sentinel because
                nothing points at Start).
            b (int | Unset): eNum of another element. Absent, 0 or -1 means 'none' (0 is safe as a sentinel because nothing
                points at Start).
            typed (str | Unset): Written by the engine (copy of eType / rType); ignored on input.
            parent_typed (list[str] | Unset): Written by the engine from the ontology; ignored on input.
            parent_type (list[str] | Unset): Written by the engine from the ontology; ignored on input.
     """

    type_: Literal['EConcrete']
    e_num: int
    e_type: str
    e_id: str
    e_tag: str | Unset = UNSET
    e_name: str | Unset = UNSET
    next_: int | Unset = UNSET
    b: int | Unset = UNSET
    typed: str | Unset = UNSET
    parent_typed: list[str] | Unset = UNSET
    parent_type: list[str] | Unset = UNSET





    def to_dict(self) -> dict[str, Any]:
        type_ = self.type_

        e_num = self.e_num

        e_type = self.e_type

        e_id = self.e_id

        e_tag = self.e_tag

        e_name = self.e_name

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
            "eID": e_id,
        })
        if e_tag is not UNSET:
            field_dict["eTag"] = e_tag
        if e_name is not UNSET:
            field_dict["eName"] = e_name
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
        type_ = cast(Literal['EConcrete'] , d.pop("type"))
        if type_ != 'EConcrete':
            raise ValueError(f"type must match const 'EConcrete', got '{type_}'")

        e_num = d.pop("eNum")

        e_type = d.pop("eType")

        e_id = d.pop("eID")

        e_tag = d.pop("eTag", UNSET)

        e_name = d.pop("eName", UNSET)

        next_ = d.pop("next", UNSET)

        b = d.pop("b", UNSET)

        typed = d.pop("typed", UNSET)

        parent_typed = cast(list[str], d.pop("parentTyped", UNSET))


        parent_type = cast(list[str], d.pop("parentType", UNSET))


        v1e_concrete = cls(
            type_=type_,
            e_num=e_num,
            e_type=e_type,
            e_id=e_id,
            e_tag=e_tag,
            e_name=e_name,
            next_=next_,
            b=b,
            typed=typed,
            parent_typed=parent_typed,
            parent_type=parent_type,
        )

        return v1e_concrete

