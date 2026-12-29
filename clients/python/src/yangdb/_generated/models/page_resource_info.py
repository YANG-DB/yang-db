from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset






T = TypeVar("T", bound="PageResourceInfo")



@_attrs_define
class PageResourceInfo:
    """ 
        Attributes:
            resource_url (str | Unset):
            resource_id (str | Unset):
            execution_time (int | Unset): milliseconds
            data_url (str | Unset):
            requested_page_size (int | Unset):
            actual_page_size (int | Unset):
            data (Any | Unset): the page's rows, when they were fetched with the page (`fetch`, or a `/run` route); their
                shape depends on the cursor type. A Cypher `RETURN` with an aggregate answers a `TableQueryResult`
            available (bool | Unset):
     """

    resource_url: str | Unset = UNSET
    resource_id: str | Unset = UNSET
    execution_time: int | Unset = UNSET
    data_url: str | Unset = UNSET
    requested_page_size: int | Unset = UNSET
    actual_page_size: int | Unset = UNSET
    data: Any | Unset = UNSET
    available: bool | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        resource_url = self.resource_url

        resource_id = self.resource_id

        execution_time = self.execution_time

        data_url = self.data_url

        requested_page_size = self.requested_page_size

        actual_page_size = self.actual_page_size

        data = self.data

        available = self.available


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if resource_url is not UNSET:
            field_dict["resourceUrl"] = resource_url
        if resource_id is not UNSET:
            field_dict["resourceId"] = resource_id
        if execution_time is not UNSET:
            field_dict["executionTime"] = execution_time
        if data_url is not UNSET:
            field_dict["dataUrl"] = data_url
        if requested_page_size is not UNSET:
            field_dict["requestedPageSize"] = requested_page_size
        if actual_page_size is not UNSET:
            field_dict["actualPageSize"] = actual_page_size
        if data is not UNSET:
            field_dict["data"] = data
        if available is not UNSET:
            field_dict["available"] = available

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        resource_url = d.pop("resourceUrl", UNSET)

        resource_id = d.pop("resourceId", UNSET)

        execution_time = d.pop("executionTime", UNSET)

        data_url = d.pop("dataUrl", UNSET)

        requested_page_size = d.pop("requestedPageSize", UNSET)

        actual_page_size = d.pop("actualPageSize", UNSET)

        data = d.pop("data", UNSET)

        available = d.pop("available", UNSET)

        page_resource_info = cls(
            resource_url=resource_url,
            resource_id=resource_id,
            execution_time=execution_time,
            data_url=data_url,
            requested_page_size=requested_page_size,
            actual_page_size=actual_page_size,
            data=data,
            available=available,
        )


        page_resource_info.additional_properties = d
        return page_resource_info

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
