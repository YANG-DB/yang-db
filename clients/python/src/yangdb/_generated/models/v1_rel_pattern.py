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

if TYPE_CHECKING:
  from ..models.v1_rel_pattern_length import V1RelPatternLength





T = TypeVar("T", bound="V1RelPattern")



@_attrs_define
class V1RelPattern:
    """ A path of between length.lower and length.upper relations of type rType.

        Attributes:
            type_ (Literal['RelPattern']):
            e_num (int): Element number, unique within the query.
            r_type (str): An entity, relation or property type name from the ontology.
            dir_ (V1Direction): R: from the previous entity to the next; L: from the next entity to the previous; RL:
                either.
            length (V1RelPatternLength):
            e_tag (str | Unset): Name that labels this element in results; unique within the query.
            wrapper (str | Unset): Optional tag for the relation in results.
            next_ (int | Unset): eNum of another element. Absent, 0 or -1 means 'none' (0 is safe as a sentinel because
                nothing points at Start).
            b (int | Unset): eNum of another element. Absent, 0 or -1 means 'none' (0 is safe as a sentinel because nothing
                points at Start).
            typed (str | Unset): Written by the engine (copy of eType / rType); ignored on input.
            parent_typed (list[str] | Unset): Written by the engine from the ontology; ignored on input.
            parent_type (list[str] | Unset): Written by the engine from the ontology; ignored on input.
     """

    type_: Literal['RelPattern']
    e_num: int
    r_type: str
    dir_: V1Direction
    length: V1RelPatternLength
    e_tag: str | Unset = UNSET
    wrapper: str | Unset = UNSET
    next_: int | Unset = UNSET
    b: int | Unset = UNSET
    typed: str | Unset = UNSET
    parent_typed: list[str] | Unset = UNSET
    parent_type: list[str] | Unset = UNSET





    def to_dict(self) -> dict[str, Any]:
        from ..models.v1_rel_pattern_length import V1RelPatternLength # noqa: PLC0415
        type_ = self.type_

        e_num = self.e_num

        r_type = self.r_type

        dir_ = self.dir_.value

        length = self.length.to_dict()

        e_tag = self.e_tag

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
            "rType": r_type,
            "dir": dir_,
            "length": length,
        })
        if e_tag is not UNSET:
            field_dict["eTag"] = e_tag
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
        from ..models.v1_rel_pattern_length import V1RelPatternLength # noqa: PLC0415
        d = dict(src_dict)
        type_ = cast(Literal['RelPattern'] , d.pop("type"))
        if type_ != 'RelPattern':
            raise ValueError(f"type must match const 'RelPattern', got '{type_}'")

        e_num = d.pop("eNum")

        r_type = d.pop("rType")

        dir_ = V1Direction(d.pop("dir"))




        length = V1RelPatternLength.from_dict(d.pop("length"))




        e_tag = d.pop("eTag", UNSET)

        wrapper = d.pop("wrapper", UNSET)

        next_ = d.pop("next", UNSET)

        b = d.pop("b", UNSET)

        typed = d.pop("typed", UNSET)

        parent_typed = cast(list[str], d.pop("parentTyped", UNSET))


        parent_type = cast(list[str], d.pop("parentType", UNSET))


        v1_rel_pattern = cls(
            type_=type_,
            e_num=e_num,
            r_type=r_type,
            dir_=dir_,
            length=length,
            e_tag=e_tag,
            wrapper=wrapper,
            next_=next_,
            b=b,
            typed=typed,
            parent_typed=parent_typed,
            parent_type=parent_type,
        )

        return v1_rel_pattern

