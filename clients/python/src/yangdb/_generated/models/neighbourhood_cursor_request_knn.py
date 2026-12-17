from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset
from typing import cast






T = TypeVar("T", bound="NeighbourhoodCursorRequestKnn")



@_attrs_define
class NeighbourhoodCursorRequestKnn:
    """ F29, neighbourhood: the k nearest of a knn_vector field among the neighbourhood; not with text or aggregate

        Attributes:
            field (str | Unset):
            vector (list[float] | Unset):
            k (int | Unset):
     """

    field: str | Unset = UNSET
    vector: list[float] | Unset = UNSET
    k: int | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        field = self.field

        vector: list[float] | Unset = UNSET
        if not isinstance(self.vector, Unset):
            vector = self.vector



        k = self.k


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if field is not UNSET:
            field_dict["field"] = field
        if vector is not UNSET:
            field_dict["vector"] = vector
        if k is not UNSET:
            field_dict["k"] = k

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        field = d.pop("field", UNSET)

        vector = cast(list[float], d.pop("vector", UNSET))


        k = d.pop("k", UNSET)

        neighbourhood_cursor_request_knn = cls(
            field=field,
            vector=vector,
            k=k,
        )


        neighbourhood_cursor_request_knn.additional_properties = d
        return neighbourhood_cursor_request_knn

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
