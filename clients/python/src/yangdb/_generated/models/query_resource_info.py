from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.query_resource_info_type_type_1 import QueryResourceInfoTypeType1
from ..models.query_resource_info_type_type_2_type_1 import QueryResourceInfoTypeType2Type1
from ..models.query_resource_info_type_type_3_type_1 import QueryResourceInfoTypeType3Type1
from ..types import UNSET, Unset
from typing import cast

if TYPE_CHECKING:
  from ..models.cursor_resource_info import CursorResourceInfo
  from ..models.error import Error





T = TypeVar("T", bound="QueryResourceInfo")



@_attrs_define
class QueryResourceInfo:
    """ A query resource: its id, its URLs, and its cursors (with their pages) when the call created them.

        Attributes:
            resource_url (str | Unset):
            resource_id (str | Unset):
            cursor_store_url (str | Unset):
            explain_plan_url (str | Unset):
            v_1_query_url (str | Unset):
            asg_url (str | Unset):
            type_ (None | QueryResourceInfoTypeType1 | QueryResourceInfoTypeType2Type1 | QueryResourceInfoTypeType3Type1 |
                Unset):
            error (Error | None | Unset):
            inner_url_resource_infos (list[QueryResourceInfo] | Unset): the query's inner queries (a query that calls
                another)
            cursor_resource_infos (list[CursorResourceInfo] | Unset):
     """

    resource_url: str | Unset = UNSET
    resource_id: str | Unset = UNSET
    cursor_store_url: str | Unset = UNSET
    explain_plan_url: str | Unset = UNSET
    v_1_query_url: str | Unset = UNSET
    asg_url: str | Unset = UNSET
    type_: None | QueryResourceInfoTypeType1 | QueryResourceInfoTypeType2Type1 | QueryResourceInfoTypeType3Type1 | Unset = UNSET
    error: Error | None | Unset = UNSET
    inner_url_resource_infos: list[QueryResourceInfo] | Unset = UNSET
    cursor_resource_infos: list[CursorResourceInfo] | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        from ..models.cursor_resource_info import CursorResourceInfo # noqa: PLC0415
        from ..models.error import Error # noqa: PLC0415
        resource_url = self.resource_url

        resource_id = self.resource_id

        cursor_store_url = self.cursor_store_url

        explain_plan_url = self.explain_plan_url

        v_1_query_url = self.v_1_query_url

        asg_url = self.asg_url

        type_: None | str | Unset
        if isinstance(self.type_, Unset):
            type_ = UNSET
        elif isinstance(self.type_, QueryResourceInfoTypeType1):
            type_ = self.type_.value
        elif isinstance(self.type_, QueryResourceInfoTypeType2Type1):
            type_ = self.type_.value
        elif isinstance(self.type_, QueryResourceInfoTypeType3Type1):
            type_ = self.type_.value
        else:
            type_ = self.type_

        error: dict[str, Any] | None | Unset
        if isinstance(self.error, Unset):
            error = UNSET
        elif isinstance(self.error, Error):
            error = self.error.to_dict()
        else:
            error = self.error

        inner_url_resource_infos: list[dict[str, Any]] | Unset = UNSET
        if not isinstance(self.inner_url_resource_infos, Unset):
            inner_url_resource_infos = []
            for inner_url_resource_infos_item_data in self.inner_url_resource_infos:
                inner_url_resource_infos_item = inner_url_resource_infos_item_data.to_dict()
                inner_url_resource_infos.append(inner_url_resource_infos_item)



        cursor_resource_infos: list[dict[str, Any]] | Unset = UNSET
        if not isinstance(self.cursor_resource_infos, Unset):
            cursor_resource_infos = []
            for cursor_resource_infos_item_data in self.cursor_resource_infos:
                cursor_resource_infos_item = cursor_resource_infos_item_data.to_dict()
                cursor_resource_infos.append(cursor_resource_infos_item)




        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if resource_url is not UNSET:
            field_dict["resourceUrl"] = resource_url
        if resource_id is not UNSET:
            field_dict["resourceId"] = resource_id
        if cursor_store_url is not UNSET:
            field_dict["cursorStoreUrl"] = cursor_store_url
        if explain_plan_url is not UNSET:
            field_dict["explainPlanUrl"] = explain_plan_url
        if v_1_query_url is not UNSET:
            field_dict["v1QueryUrl"] = v_1_query_url
        if asg_url is not UNSET:
            field_dict["asgUrl"] = asg_url
        if type_ is not UNSET:
            field_dict["type"] = type_
        if error is not UNSET:
            field_dict["error"] = error
        if inner_url_resource_infos is not UNSET:
            field_dict["innerUrlResourceInfos"] = inner_url_resource_infos
        if cursor_resource_infos is not UNSET:
            field_dict["cursorResourceInfos"] = cursor_resource_infos

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        from ..models.cursor_resource_info import CursorResourceInfo # noqa: PLC0415
        from ..models.error import Error # noqa: PLC0415
        d = dict(src_dict)
        resource_url = d.pop("resourceUrl", UNSET)

        resource_id = d.pop("resourceId", UNSET)

        cursor_store_url = d.pop("cursorStoreUrl", UNSET)

        explain_plan_url = d.pop("explainPlanUrl", UNSET)

        v_1_query_url = d.pop("v1QueryUrl", UNSET)

        asg_url = d.pop("asgUrl", UNSET)

        def _parse_type_(data: object) -> None | QueryResourceInfoTypeType1 | QueryResourceInfoTypeType2Type1 | QueryResourceInfoTypeType3Type1 | Unset:
            if data is None:
                return data
            if isinstance(data, Unset):
                return data
            try:
                if not isinstance(data, str):
                    raise TypeError()
                type_type_1 = QueryResourceInfoTypeType1(data)



                return type_type_1
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            try:
                if not isinstance(data, str):
                    raise TypeError()
                type_type_2_type_1 = QueryResourceInfoTypeType2Type1(data)



                return type_type_2_type_1
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            try:
                if not isinstance(data, str):
                    raise TypeError()
                type_type_3_type_1 = QueryResourceInfoTypeType3Type1(data)



                return type_type_3_type_1
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            return cast(None | QueryResourceInfoTypeType1 | QueryResourceInfoTypeType2Type1 | QueryResourceInfoTypeType3Type1 | Unset, data)

        type_ = _parse_type_(d.pop("type", UNSET))


        def _parse_error(data: object) -> Error | None | Unset:
            if data is None:
                return data
            if isinstance(data, Unset):
                return data
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                error_type_0 = Error.from_dict(data)



                return error_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            return cast(Error | None | Unset, data)

        error = _parse_error(d.pop("error", UNSET))


        _inner_url_resource_infos = d.pop("innerUrlResourceInfos", UNSET)
        inner_url_resource_infos: list[QueryResourceInfo] | Unset = UNSET
        if _inner_url_resource_infos is not UNSET:
            inner_url_resource_infos = []
            for inner_url_resource_infos_item_data in _inner_url_resource_infos:
                inner_url_resource_infos_item = QueryResourceInfo.from_dict(inner_url_resource_infos_item_data)



                inner_url_resource_infos.append(inner_url_resource_infos_item)


        _cursor_resource_infos = d.pop("cursorResourceInfos", UNSET)
        cursor_resource_infos: list[CursorResourceInfo] | Unset = UNSET
        if _cursor_resource_infos is not UNSET:
            cursor_resource_infos = []
            for cursor_resource_infos_item_data in _cursor_resource_infos:
                cursor_resource_infos_item = CursorResourceInfo.from_dict(cursor_resource_infos_item_data)



                cursor_resource_infos.append(cursor_resource_infos_item)


        query_resource_info = cls(
            resource_url=resource_url,
            resource_id=resource_id,
            cursor_store_url=cursor_store_url,
            explain_plan_url=explain_plan_url,
            v_1_query_url=v_1_query_url,
            asg_url=asg_url,
            type_=type_,
            error=error,
            inner_url_resource_infos=inner_url_resource_infos,
            cursor_resource_infos=cursor_resource_infos,
        )


        query_resource_info.additional_properties = d
        return query_resource_info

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
