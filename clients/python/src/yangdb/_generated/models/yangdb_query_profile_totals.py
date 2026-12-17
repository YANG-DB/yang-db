from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset







T = TypeVar("T", bound="YANGDBQueryProfileTotals")



@_attrs_define
class YANGDBQueryProfileTotals:
    """ 
        Attributes:
            requests (int):
            hits (int):
            ms (float):
            opensearch_ms (float):
     """

    requests: int
    hits: int
    ms: float
    opensearch_ms: float
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        requests = self.requests

        hits = self.hits

        ms = self.ms

        opensearch_ms = self.opensearch_ms


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
            "requests": requests,
            "hits": hits,
            "ms": ms,
            "opensearchMs": opensearch_ms,
        })

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        requests = d.pop("requests")

        hits = d.pop("hits")

        ms = d.pop("ms")

        opensearch_ms = d.pop("opensearchMs")

        yangdb_query_profile_totals = cls(
            requests=requests,
            hits=hits,
            ms=ms,
            opensearch_ms=opensearch_ms,
        )


        yangdb_query_profile_totals.additional_properties = d
        return yangdb_query_profile_totals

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
