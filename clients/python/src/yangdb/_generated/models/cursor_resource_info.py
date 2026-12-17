from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset
from typing import cast

if TYPE_CHECKING:
  from ..models.basic_cursor_request import BasicCursorRequest
  from ..models.csv_cursor_request import CsvCursorRequest
  from ..models.error import Error
  from ..models.find_paths_cursor_request import FindPathsCursorRequest
  from ..models.graph_cursor_request import GraphCursorRequest
  from ..models.graph_hierarchy_cursor_request import GraphHierarchyCursorRequest
  from ..models.inner_cursor_request import InnerCursorRequest
  from ..models.neighbourhood_cursor_request import NeighbourhoodCursorRequest
  from ..models.page_resource_info import PageResourceInfo
  from ..models.projection_cursor_request import ProjectionCursorRequest
  from ..models.query_profile_step_info import QueryProfileStepInfo
  from ..models.subgraph_cursor_request import SubgraphCursorRequest





T = TypeVar("T", bound="CursorResourceInfo")



@_attrs_define
class CursorResourceInfo:
    """ 
        Attributes:
            resource_url (str | Unset):
            resource_id (str | Unset):
            error (Error | None | Unset):
            state (str | Unset): set while a cursor is being created or after it failed
            cursor_request (BasicCursorRequest | CsvCursorRequest | FindPathsCursorRequest | GraphCursorRequest |
                GraphHierarchyCursorRequest | InnerCursorRequest | NeighbourhoodCursorRequest | None | ProjectionCursorRequest |
                SubgraphCursorRequest | Unset):
            page_store_url (str | Unset):
            profile_info (list[QueryProfileStepInfo] | Unset):
            page_resource_infos (list[PageResourceInfo] | Unset):
     """

    resource_url: str | Unset = UNSET
    resource_id: str | Unset = UNSET
    error: Error | None | Unset = UNSET
    state: str | Unset = UNSET
    cursor_request: BasicCursorRequest | CsvCursorRequest | FindPathsCursorRequest | GraphCursorRequest | GraphHierarchyCursorRequest | InnerCursorRequest | NeighbourhoodCursorRequest | None | ProjectionCursorRequest | SubgraphCursorRequest | Unset = UNSET
    page_store_url: str | Unset = UNSET
    profile_info: list[QueryProfileStepInfo] | Unset = UNSET
    page_resource_infos: list[PageResourceInfo] | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        from ..models.basic_cursor_request import BasicCursorRequest # noqa: PLC0415
        from ..models.csv_cursor_request import CsvCursorRequest # noqa: PLC0415
        from ..models.error import Error # noqa: PLC0415
        from ..models.find_paths_cursor_request import FindPathsCursorRequest # noqa: PLC0415
        from ..models.graph_cursor_request import GraphCursorRequest # noqa: PLC0415
        from ..models.graph_hierarchy_cursor_request import GraphHierarchyCursorRequest # noqa: PLC0415
        from ..models.inner_cursor_request import InnerCursorRequest # noqa: PLC0415
        from ..models.neighbourhood_cursor_request import NeighbourhoodCursorRequest # noqa: PLC0415
        from ..models.page_resource_info import PageResourceInfo # noqa: PLC0415
        from ..models.projection_cursor_request import ProjectionCursorRequest # noqa: PLC0415
        from ..models.query_profile_step_info import QueryProfileStepInfo # noqa: PLC0415
        from ..models.subgraph_cursor_request import SubgraphCursorRequest # noqa: PLC0415
        resource_url = self.resource_url

        resource_id = self.resource_id

        error: dict[str, Any] | None | Unset
        if isinstance(self.error, Unset):
            error = UNSET
        elif isinstance(self.error, Error):
            error = self.error.to_dict()
        else:
            error = self.error

        state = self.state

        cursor_request: dict[str, Any] | None | Unset
        if isinstance(self.cursor_request, Unset):
            cursor_request = UNSET
        elif isinstance(self.cursor_request, BasicCursorRequest):
            cursor_request = self.cursor_request.to_dict()
        elif isinstance(self.cursor_request, GraphCursorRequest):
            cursor_request = self.cursor_request.to_dict()
        elif isinstance(self.cursor_request, GraphHierarchyCursorRequest):
            cursor_request = self.cursor_request.to_dict()
        elif isinstance(self.cursor_request, SubgraphCursorRequest):
            cursor_request = self.cursor_request.to_dict()
        elif isinstance(self.cursor_request, NeighbourhoodCursorRequest):
            cursor_request = self.cursor_request.to_dict()
        elif isinstance(self.cursor_request, FindPathsCursorRequest):
            cursor_request = self.cursor_request.to_dict()
        elif isinstance(self.cursor_request, CsvCursorRequest):
            cursor_request = self.cursor_request.to_dict()
        elif isinstance(self.cursor_request, ProjectionCursorRequest):
            cursor_request = self.cursor_request.to_dict()
        elif isinstance(self.cursor_request, InnerCursorRequest):
            cursor_request = self.cursor_request.to_dict()
        else:
            cursor_request = self.cursor_request

        page_store_url = self.page_store_url

        profile_info: list[dict[str, Any]] | Unset = UNSET
        if not isinstance(self.profile_info, Unset):
            profile_info = []
            for profile_info_item_data in self.profile_info:
                profile_info_item = profile_info_item_data.to_dict()
                profile_info.append(profile_info_item)



        page_resource_infos: list[dict[str, Any]] | Unset = UNSET
        if not isinstance(self.page_resource_infos, Unset):
            page_resource_infos = []
            for page_resource_infos_item_data in self.page_resource_infos:
                page_resource_infos_item = page_resource_infos_item_data.to_dict()
                page_resource_infos.append(page_resource_infos_item)




        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if resource_url is not UNSET:
            field_dict["resourceUrl"] = resource_url
        if resource_id is not UNSET:
            field_dict["resourceId"] = resource_id
        if error is not UNSET:
            field_dict["error"] = error
        if state is not UNSET:
            field_dict["state"] = state
        if cursor_request is not UNSET:
            field_dict["cursorRequest"] = cursor_request
        if page_store_url is not UNSET:
            field_dict["pageStoreUrl"] = page_store_url
        if profile_info is not UNSET:
            field_dict["profileInfo"] = profile_info
        if page_resource_infos is not UNSET:
            field_dict["pageResourceInfos"] = page_resource_infos

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        from ..models.basic_cursor_request import BasicCursorRequest # noqa: PLC0415
        from ..models.csv_cursor_request import CsvCursorRequest # noqa: PLC0415
        from ..models.error import Error # noqa: PLC0415
        from ..models.find_paths_cursor_request import FindPathsCursorRequest # noqa: PLC0415
        from ..models.graph_cursor_request import GraphCursorRequest # noqa: PLC0415
        from ..models.graph_hierarchy_cursor_request import GraphHierarchyCursorRequest # noqa: PLC0415
        from ..models.inner_cursor_request import InnerCursorRequest # noqa: PLC0415
        from ..models.neighbourhood_cursor_request import NeighbourhoodCursorRequest # noqa: PLC0415
        from ..models.page_resource_info import PageResourceInfo # noqa: PLC0415
        from ..models.projection_cursor_request import ProjectionCursorRequest # noqa: PLC0415
        from ..models.query_profile_step_info import QueryProfileStepInfo # noqa: PLC0415
        from ..models.subgraph_cursor_request import SubgraphCursorRequest # noqa: PLC0415
        d = dict(src_dict)
        resource_url = d.pop("resourceUrl", UNSET)

        resource_id = d.pop("resourceId", UNSET)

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


        state = d.pop("state", UNSET)

        def _parse_cursor_request(data: object) -> BasicCursorRequest | CsvCursorRequest | FindPathsCursorRequest | GraphCursorRequest | GraphHierarchyCursorRequest | InnerCursorRequest | NeighbourhoodCursorRequest | None | ProjectionCursorRequest | SubgraphCursorRequest | Unset:
            if data is None:
                return data
            if isinstance(data, Unset):
                return data
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                componentsschemas_create_cursor_request_type_0 = BasicCursorRequest.from_dict(data)



                return componentsschemas_create_cursor_request_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                componentsschemas_create_cursor_request_type_1 = GraphCursorRequest.from_dict(data)



                return componentsschemas_create_cursor_request_type_1
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                componentsschemas_create_cursor_request_type_2 = GraphHierarchyCursorRequest.from_dict(data)



                return componentsschemas_create_cursor_request_type_2
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                componentsschemas_create_cursor_request_type_3 = SubgraphCursorRequest.from_dict(data)



                return componentsschemas_create_cursor_request_type_3
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                componentsschemas_create_cursor_request_type_4 = NeighbourhoodCursorRequest.from_dict(data)



                return componentsschemas_create_cursor_request_type_4
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                componentsschemas_create_cursor_request_type_5 = FindPathsCursorRequest.from_dict(data)



                return componentsschemas_create_cursor_request_type_5
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                componentsschemas_create_cursor_request_type_6 = CsvCursorRequest.from_dict(data)



                return componentsschemas_create_cursor_request_type_6
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                componentsschemas_create_cursor_request_type_7 = ProjectionCursorRequest.from_dict(data)



                return componentsschemas_create_cursor_request_type_7
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                componentsschemas_create_cursor_request_type_8 = InnerCursorRequest.from_dict(data)



                return componentsschemas_create_cursor_request_type_8
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            return cast(BasicCursorRequest | CsvCursorRequest | FindPathsCursorRequest | GraphCursorRequest | GraphHierarchyCursorRequest | InnerCursorRequest | NeighbourhoodCursorRequest | None | ProjectionCursorRequest | SubgraphCursorRequest | Unset, data)

        cursor_request = _parse_cursor_request(d.pop("cursorRequest", UNSET))


        page_store_url = d.pop("pageStoreUrl", UNSET)

        _profile_info = d.pop("profileInfo", UNSET)
        profile_info: list[QueryProfileStepInfo] | Unset = UNSET
        if _profile_info is not UNSET:
            profile_info = []
            for profile_info_item_data in _profile_info:
                profile_info_item = QueryProfileStepInfo.from_dict(profile_info_item_data)



                profile_info.append(profile_info_item)


        _page_resource_infos = d.pop("pageResourceInfos", UNSET)
        page_resource_infos: list[PageResourceInfo] | Unset = UNSET
        if _page_resource_infos is not UNSET:
            page_resource_infos = []
            for page_resource_infos_item_data in _page_resource_infos:
                page_resource_infos_item = PageResourceInfo.from_dict(page_resource_infos_item_data)



                page_resource_infos.append(page_resource_infos_item)


        cursor_resource_info = cls(
            resource_url=resource_url,
            resource_id=resource_id,
            error=error,
            state=state,
            cursor_request=cursor_request,
            page_store_url=page_store_url,
            profile_info=profile_info,
            page_resource_infos=page_resource_infos,
        )


        cursor_resource_info.additional_properties = d
        return cursor_resource_info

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
