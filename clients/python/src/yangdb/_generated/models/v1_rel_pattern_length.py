from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset







T = TypeVar("T", bound="V1RelPatternLength")



@_attrs_define
class V1RelPatternLength:
    """ 
        Attributes:
            lower (int):
            upper (int):
     """

    lower: int
    upper: int





    def to_dict(self) -> dict[str, Any]:
        lower = self.lower

        upper = self.upper


        field_dict: dict[str, Any] = {}

        field_dict.update({
            "lower": lower,
            "upper": upper,
        })

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        lower = d.pop("lower")

        upper = d.pop("upper")

        v1_rel_pattern_length = cls(
            lower=lower,
            upper=upper,
        )

        return v1_rel_pattern_length

