from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset
from typing import cast






T = TypeVar("T", bound="BudgetBreach")



@_attrs_define
class BudgetBreach:
    """ The `truncated` field of a result that a limit cut short

        Attributes:
            budget (str): the limit that was hit, such as `maxNodes` or `maxGroups`
            limit (int):
            hop (str | Unset): the tag of the pattern's step, when the limit belongs to one
            effect (str | Unset): counts only: what the cut does to the numbers
            alternatives (list[str] | Unset): counts only: ways to the full answer, with the names of the settings
     """

    budget: str
    limit: int
    hop: str | Unset = UNSET
    effect: str | Unset = UNSET
    alternatives: list[str] | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        budget = self.budget

        limit = self.limit

        hop = self.hop

        effect = self.effect

        alternatives: list[str] | Unset = UNSET
        if not isinstance(self.alternatives, Unset):
            alternatives = self.alternatives




        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
            "budget": budget,
            "limit": limit,
        })
        if hop is not UNSET:
            field_dict["hop"] = hop
        if effect is not UNSET:
            field_dict["effect"] = effect
        if alternatives is not UNSET:
            field_dict["alternatives"] = alternatives

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        budget = d.pop("budget")

        limit = d.pop("limit")

        hop = d.pop("hop", UNSET)

        effect = d.pop("effect", UNSET)

        alternatives = cast(list[str], d.pop("alternatives", UNSET))


        budget_breach = cls(
            budget=budget,
            limit=limit,
            hop=hop,
            effect=effect,
            alternatives=alternatives,
        )


        budget_breach.additional_properties = d
        return budget_breach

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
