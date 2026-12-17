from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset






T = TypeVar("T", bound="QueryProfileStepAsg")



@_attrs_define
class QueryProfileStepAsg:
    """ 
        Attributes:
            e_num (int):
            kind (str):
            tag (str | Unset):
            label (str | Unset):
     """

    e_num: int
    kind: str
    tag: str | Unset = UNSET
    label: str | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        e_num = self.e_num

        kind = self.kind

        tag = self.tag

        label = self.label


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
            "eNum": e_num,
            "kind": kind,
        })
        if tag is not UNSET:
            field_dict["tag"] = tag
        if label is not UNSET:
            field_dict["label"] = label

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        e_num = d.pop("eNum")

        kind = d.pop("kind")

        tag = d.pop("tag", UNSET)

        label = d.pop("label", UNSET)

        query_profile_step_asg = cls(
            e_num=e_num,
            kind=kind,
            tag=tag,
            label=label,
        )


        query_profile_step_asg.additional_properties = d
        return query_profile_step_asg

    @property
    def additional_keys(self) -> list[str]:
        return list(self.additional_properties.keys())

    def __getitem__(self, key: str) -> Any:
        return self.additional_properties[key]

    def __setitem__(self, key: str, value: Any) -> None:
        self.additional_properties[key] = value

    def __delitem__(self, key: str) -> None:
        del self.additional_properties[key]

    def __contains__(self, key: str) -> bool:
        return key in self.additional_properties
