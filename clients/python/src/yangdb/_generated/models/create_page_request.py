from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset






T = TypeVar("T", bound="CreatePageRequest")



@_attrs_define
class CreatePageRequest:
    """ 
        Attributes:
            page_size (int | Unset):  Default: 1000.
            fetch (bool | Unset): Fetch the page's data in the same call
     """

    page_size: int | Unset = 1000
    fetch: bool | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        page_size = self.page_size

        fetch = self.fetch


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if page_size is not UNSET:
            field_dict["pageSize"] = page_size
        if fetch is not UNSET:
            field_dict["fetch"] = fetch

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        page_size = d.pop("pageSize", UNSET)

        fetch = d.pop("fetch", UNSET)

        create_page_request = cls(
            page_size=page_size,
            fetch=fetch,
        )


        create_page_request.additional_properties = d
        return create_page_request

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
