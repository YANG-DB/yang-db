from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset






T = TypeVar("T", bound="QueryProfileStepInfo")



@_attrs_define
class QueryProfileStepInfo:
    """ A traversal step of the cursor's profile. Zero and empty fields are left out.

        Attributes:
            step_name (str | Unset):
            step_count (int | Unset):
            batch_size (int | Unset):
            step_query (str | Unset):
     """

    step_name: str | Unset = UNSET
    step_count: int | Unset = UNSET
    batch_size: int | Unset = UNSET
    step_query: str | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        step_name = self.step_name

        step_count = self.step_count

        batch_size = self.batch_size

        step_query = self.step_query


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if step_name is not UNSET:
            field_dict["stepName"] = step_name
        if step_count is not UNSET:
            field_dict["stepCount"] = step_count
        if batch_size is not UNSET:
            field_dict["batchSize"] = batch_size
        if step_query is not UNSET:
            field_dict["stepQuery"] = step_query

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        step_name = d.pop("stepName", UNSET)

        step_count = d.pop("stepCount", UNSET)

        batch_size = d.pop("batchSize", UNSET)

        step_query = d.pop("stepQuery", UNSET)

        query_profile_step_info = cls(
            step_name=step_name,
            step_count=step_count,
            batch_size=batch_size,
            step_query=step_query,
        )


        query_profile_step_info.additional_properties = d
        return query_profile_step_info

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
