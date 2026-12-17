from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset






T = TypeVar("T", bound="SubgraphRank")



@_attrs_define
class SubgraphRank:
    """ F25, subgraph cursor only: score each node by spreading activation from the start nodes (hop 0 scores 1; each edge
    outward multiplies by decay and its weight; paths add up) and return nodes best first, each with a score. Bad values
    are refused with 400

        Attributes:
            decay (float | Unset): What one hop multiplies the score by Default: 0.5.
            weight_property (str | Unset): An edge property whose number also multiplies the score along that edge; missing
                or not a number = 1
            top_k (int | Unset): Keep only the best topK new nodes of each page, and the edges between kept nodes
     """

    decay: float | Unset = 0.5
    weight_property: str | Unset = UNSET
    top_k: int | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        decay = self.decay

        weight_property = self.weight_property

        top_k = self.top_k


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if decay is not UNSET:
            field_dict["decay"] = decay
        if weight_property is not UNSET:
            field_dict["weightProperty"] = weight_property
        if top_k is not UNSET:
            field_dict["topK"] = top_k

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        decay = d.pop("decay", UNSET)

        weight_property = d.pop("weightProperty", UNSET)

        top_k = d.pop("topK", UNSET)

        subgraph_rank = cls(
            decay=decay,
            weight_property=weight_property,
            top_k=top_k,
        )


        subgraph_rank.additional_properties = d
        return subgraph_rank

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
