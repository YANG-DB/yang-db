from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset






T = TypeVar("T", bound="RefreshMaterializedEntityResponse409Type1Error")



@_attrs_define
class RefreshMaterializedEntityResponse409Type1Error:
    """ 
        Attributes:
            message (str | Unset):
            budget (str | Unset):
            limit (int | Unset):
            hop (str | Unset):
            state (str | Unset): a page of a cursor: its state, `running_elsewhere`, `interrupted`, `done` or `failed` (a
                projection that failed)
            retry_after_seconds (int | Unset):
     """

    message: str | Unset = UNSET
    budget: str | Unset = UNSET
    limit: int | Unset = UNSET
    hop: str | Unset = UNSET
    state: str | Unset = UNSET
    retry_after_seconds: int | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        message = self.message

        budget = self.budget

        limit = self.limit

        hop = self.hop

        state = self.state

        retry_after_seconds = self.retry_after_seconds


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if message is not UNSET:
            field_dict["message"] = message
        if budget is not UNSET:
            field_dict["budget"] = budget
        if limit is not UNSET:
            field_dict["limit"] = limit
        if hop is not UNSET:
            field_dict["hop"] = hop
        if state is not UNSET:
            field_dict["state"] = state
        if retry_after_seconds is not UNSET:
            field_dict["retryAfterSeconds"] = retry_after_seconds

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        message = d.pop("message", UNSET)

        budget = d.pop("budget", UNSET)

        limit = d.pop("limit", UNSET)

        hop = d.pop("hop", UNSET)

        state = d.pop("state", UNSET)

        retry_after_seconds = d.pop("retryAfterSeconds", UNSET)

        refresh_materialized_entity_response_409_type_1_error = cls(
            message=message,
            budget=budget,
            limit=limit,
            hop=hop,
            state=state,
            retry_after_seconds=retry_after_seconds,
        )


        refresh_materialized_entity_response_409_type_1_error.additional_properties = d
        return refresh_materialized_entity_response_409_type_1_error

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
