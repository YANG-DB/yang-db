from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset
from typing import cast






T = TypeVar("T", bound="StoreResourceInfo")



@_attrs_define
class StoreResourceInfo:
    """ 
        Attributes:
            resource_url (str | Unset):
            resource_id (None | str | Unset):
            resource_urls (list[str] | Unset):
     """

    resource_url: str | Unset = UNSET
    resource_id: None | str | Unset = UNSET
    resource_urls: list[str] | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        resource_url = self.resource_url

        resource_id: None | str | Unset
        if isinstance(self.resource_id, Unset):
            resource_id = UNSET
        else:
            resource_id = self.resource_id

        resource_urls: list[str] | Unset = UNSET
        if not isinstance(self.resource_urls, Unset):
            resource_urls = self.resource_urls




        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if resource_url is not UNSET:
            field_dict["resourceUrl"] = resource_url
        if resource_id is not UNSET:
            field_dict["resourceId"] = resource_id
        if resource_urls is not UNSET:
            field_dict["resourceUrls"] = resource_urls

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        resource_url = d.pop("resourceUrl", UNSET)

        def _parse_resource_id(data: object) -> None | str | Unset:
            if data is None:
                return data
            if isinstance(data, Unset):
                return data
            return cast(None | str | Unset, data)

        resource_id = _parse_resource_id(d.pop("resourceId", UNSET))


        resource_urls = cast(list[str], d.pop("resourceUrls", UNSET))


        store_resource_info = cls(
            resource_url=resource_url,
            resource_id=resource_id,
            resource_urls=resource_urls,
        )


        store_resource_info.additional_properties = d
        return store_resource_info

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
