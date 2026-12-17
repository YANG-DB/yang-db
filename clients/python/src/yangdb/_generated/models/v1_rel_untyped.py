from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.v1_direction import V1Direction
from ..types import UNSET, Unset
from typing import cast
from typing import Literal, cast






T = TypeVar("T", bound="V1RelUntyped")



@_attrs_define
class V1RelUntyped:
    """ One relation of any type in vTypes and of no type in nvTypes. An empty or missing vTypes (or ["_all"]) means any
    relation type the side-A entity allows (KNOWN_ISSUES Q19, fixed in 0.15).

        Attributes:
            type_ (Literal['RelUntyped']):
            e_num (int): Element number, unique within the query.
            dir_ (V1Direction): R: from the previous entity to the next; L: from the next entity to the previous; RL:
                either.
            e_tag (str | Unset): Name that labels this element in results; unique within the query.
            v_types (list[str] | Unset):
            nv_types (list[str] | Unset):
            wrapper (str | Unset): Optional tag for the relation in results.
            next_ (int | Unset): eNum of another element. Absent, 0 or -1 means 'none' (0 is safe as a sentinel because
                nothing points at Start).
            b (int | Unset): eNum of another element. Absent, 0 or -1 means 'none' (0 is safe as a sentinel because nothing
                points at Start).
            typed (str | Unset): Written by the engine (copy of eType / rType); ignored on input.
            parent_typed (list[str] | Unset): Written by the engine from the ontology; ignored on input.
            parent_type (list[str] | Unset): Written by the engine from the ontology; ignored on input.
     """

    type_: Literal['RelUntyped']
    e_num: int
    dir_: V1Direction
    e_tag: str | Unset = UNSET
    v_types: list[str] | Unset = UNSET
    nv_types: list[str] | Unset = UNSET
    wrapper: str | Unset = UNSET
    next_: int | Unset = UNSET
    b: int | Unset = UNSET
    typed: str | Unset = UNSET
    parent_typed: list[str] | Unset = UNSET
    parent_type: list[str] | Unset = UNSET





    def to_dict(self) -> dict[str, Any]:
        type_ = self.type_

        e_num = self.e_num

        dir_ = self.dir_.value

        e_tag = self.e_tag

        v_types: list[str] | Unset = UNSET
        if not isinstance(self.v_types, Unset):
            v_types = self.v_types



        nv_types: list[str] | Unset = UNSET
        if not isinstance(self.nv_types, Unset):
            nv_types = self.nv_types



        wrapper = self.wrapper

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
            "dir": dir_,
        })
        if e_tag is not UNSET:
            field_dict["eTag"] = e_tag
        if v_types is not UNSET:
            field_dict["vTypes"] = v_types
        if nv_types is not UNSET:
            field_dict["nvTypes"] = nv_types
        if wrapper is not UNSET:
            field_dict["wrapper"] = wrapper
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
        type_ = cast(Literal['RelUntyped'] , d.pop("type"))
        if type_ != 'RelUntyped':
            raise ValueError(f"type must match const 'RelUntyped', got '{type_}'")

        e_num = d.pop("eNum")

        dir_ = V1Direction(d.pop("dir"))




        e_tag = d.pop("eTag", UNSET)

        v_types = cast(list[str], d.pop("vTypes", UNSET))


        nv_types = cast(list[str], d.pop("nvTypes", UNSET))


        wrapper = d.pop("wrapper", UNSET)

        next_ = d.pop("next", UNSET)

        b = d.pop("b", UNSET)

        typed = d.pop("typed", UNSET)

        parent_typed = cast(list[str], d.pop("parentTyped", UNSET))


        parent_type = cast(list[str], d.pop("parentType", UNSET))


        v1_rel_untyped = cls(
            type_=type_,
            e_num=e_num,
            dir_=dir_,
            e_tag=e_tag,
            v_types=v_types,
            nv_types=nv_types,
            wrapper=wrapper,
            next_=next_,
            b=b,
            typed=typed,
            parent_typed=parent_typed,
            parent_type=parent_type,
        )

        return v1_rel_untyped

