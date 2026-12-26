from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.error_budget import ErrorBudget
from ..types import UNSET, Unset






T = TypeVar("T", bound="Error")



@_attrs_define
class Error:
    """ An error the engine answers. A refused traversal budget (422) also names the budget, its limit and the hop as
    fields; a neighbourhood too large (maxIds) names the limit and the hop. The text in errorDescription is unchanged
    and stays the reference.

        Attributes:
            error_code (str | Unset):
            error_description (str | Unset):
            budget (ErrorBudget | Unset): on a refused traversal budget only: the budget that ran out
            limit (int | Unset): on a refused budget or a neighbourhood too large only: the limit that was passed
            hop (str | Unset): on a refused budget or a neighbourhood too large only: the pattern tag of the step
            retry_after_seconds (int | Unset): on a cursor another engine task holds only (409): ask again after this many
                seconds
     """

    error_code: str | Unset = UNSET
    error_description: str | Unset = UNSET
    budget: ErrorBudget | Unset = UNSET
    limit: int | Unset = UNSET
    hop: str | Unset = UNSET
    retry_after_seconds: int | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        error_code = self.error_code

        error_description = self.error_description

        budget: str | Unset = UNSET
        if not isinstance(self.budget, Unset):
            budget = self.budget.value


        limit = self.limit

        hop = self.hop

        retry_after_seconds = self.retry_after_seconds


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if error_code is not UNSET:
            field_dict["errorCode"] = error_code
        if error_description is not UNSET:
            field_dict["errorDescription"] = error_description
        if budget is not UNSET:
            field_dict["budget"] = budget
        if limit is not UNSET:
            field_dict["limit"] = limit
        if hop is not UNSET:
            field_dict["hop"] = hop
        if retry_after_seconds is not UNSET:
            field_dict["retryAfterSeconds"] = retry_after_seconds

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        error_code = d.pop("errorCode", UNSET)

        error_description = d.pop("errorDescription", UNSET)

        _budget = d.pop("budget", UNSET)
        budget: ErrorBudget | Unset
        if isinstance(_budget,  Unset):
            budget = UNSET
        else:
            budget = ErrorBudget(_budget)




        limit = d.pop("limit", UNSET)

        hop = d.pop("hop", UNSET)

        retry_after_seconds = d.pop("retryAfterSeconds", UNSET)

        error = cls(
            error_code=error_code,
            error_description=error_description,
            budget=budget,
            limit=limit,
            hop=hop,
            retry_after_seconds=retry_after_seconds,
        )


        error.additional_properties = d
        return error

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
