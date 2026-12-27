from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.cursor_request_base_include import CursorRequestBaseInclude
from ..models.inner_cursor_request_cursor_type import InnerCursorRequestCursorType
from ..types import UNSET, Unset
from typing import cast

if TYPE_CHECKING:
  from ..models.basic_cursor_request import BasicCursorRequest
  from ..models.create_page_request import CreatePageRequest
  from ..models.csv_cursor_request import CsvCursorRequest
  from ..models.find_paths_cursor_request import FindPathsCursorRequest
  from ..models.graph_cursor_request import GraphCursorRequest
  from ..models.graph_hierarchy_cursor_request import GraphHierarchyCursorRequest
  from ..models.neighbourhood_cursor_request import NeighbourhoodCursorRequest
  from ..models.projection_cursor_request import ProjectionCursorRequest
  from ..models.subgraph_cursor_request import SubgraphCursorRequest
  from ..models.traversal_budget import TraversalBudget





T = TypeVar("T", bound="InnerCursorRequest")



@_attrs_define
class InnerCursorRequest:
    """ Used by the engine for a query with inner queries: wraps the outer cursor request.

        Attributes:
            cursor_type (InnerCursorRequestCursorType):
            max_execution_time (int | Unset): Milliseconds Default: 600000.
            profile (bool | Unset):  Default: False.
            ontology (None | str | Unset):
            include (CursorRequestBaseInclude | Unset):  Default: CursorRequestBaseInclude.ALL.
            create_page_request (CreatePageRequest | Unset):
            consistent (bool | Unset): read one consistent snapshot of the index for the whole cursor (an OpenSearch point
                in time); left out, the engine's `opensearch.paging.mode` decides. A paths, forwardPaths, csv or subgraph cursor
                that does continues on another engine task, or after a restart, and a projection is run again there from its
                first row (F35.3b)
            budget (TraversalBudget | Unset): F26: limits on this cursor's traversal. Each lowers the engine's cap
                (fuse.traversal.budget.*), never raises it; left out = the cap
            cursor_request (BasicCursorRequest | CsvCursorRequest | FindPathsCursorRequest | GraphCursorRequest |
                GraphHierarchyCursorRequest | InnerCursorRequest | NeighbourhoodCursorRequest | None | ProjectionCursorRequest |
                SubgraphCursorRequest | Unset):
     """

    cursor_type: InnerCursorRequestCursorType
    max_execution_time: int | Unset = 600000
    profile: bool | Unset = False
    ontology: None | str | Unset = UNSET
    include: CursorRequestBaseInclude | Unset = CursorRequestBaseInclude.ALL
    create_page_request: CreatePageRequest | Unset = UNSET
    consistent: bool | Unset = UNSET
    budget: TraversalBudget | Unset = UNSET
    cursor_request: BasicCursorRequest | CsvCursorRequest | FindPathsCursorRequest | GraphCursorRequest | GraphHierarchyCursorRequest | InnerCursorRequest | NeighbourhoodCursorRequest | None | ProjectionCursorRequest | SubgraphCursorRequest | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        from ..models.basic_cursor_request import BasicCursorRequest # noqa: PLC0415
        from ..models.create_page_request import CreatePageRequest # noqa: PLC0415
        from ..models.csv_cursor_request import CsvCursorRequest # noqa: PLC0415
        from ..models.find_paths_cursor_request import FindPathsCursorRequest # noqa: PLC0415
        from ..models.graph_cursor_request import GraphCursorRequest # noqa: PLC0415
        from ..models.graph_hierarchy_cursor_request import GraphHierarchyCursorRequest # noqa: PLC0415
        from ..models.neighbourhood_cursor_request import NeighbourhoodCursorRequest # noqa: PLC0415
        from ..models.projection_cursor_request import ProjectionCursorRequest # noqa: PLC0415
        from ..models.subgraph_cursor_request import SubgraphCursorRequest # noqa: PLC0415
        from ..models.traversal_budget import TraversalBudget # noqa: PLC0415
        cursor_type = self.cursor_type.value

        max_execution_time = self.max_execution_time

        profile = self.profile

        ontology: None | str | Unset
        if isinstance(self.ontology, Unset):
            ontology = UNSET
        else:
            ontology = self.ontology

        include: str | Unset = UNSET
        if not isinstance(self.include, Unset):
            include = self.include.value


        create_page_request: dict[str, Any] | Unset = UNSET
        if not isinstance(self.create_page_request, Unset):
            create_page_request = self.create_page_request.to_dict()

        consistent = self.consistent

        budget: dict[str, Any] | Unset = UNSET
        if not isinstance(self.budget, Unset):
            budget = self.budget.to_dict()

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


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
            "cursorType": cursor_type,
        })
        if max_execution_time is not UNSET:
            field_dict["maxExecutionTime"] = max_execution_time
        if profile is not UNSET:
            field_dict["profile"] = profile
        if ontology is not UNSET:
            field_dict["ontology"] = ontology
        if include is not UNSET:
            field_dict["include"] = include
        if create_page_request is not UNSET:
            field_dict["createPageRequest"] = create_page_request
        if consistent is not UNSET:
            field_dict["consistent"] = consistent
        if budget is not UNSET:
            field_dict["budget"] = budget
        if cursor_request is not UNSET:
            field_dict["cursorRequest"] = cursor_request

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        from ..models.basic_cursor_request import BasicCursorRequest # noqa: PLC0415
        from ..models.create_page_request import CreatePageRequest # noqa: PLC0415
        from ..models.csv_cursor_request import CsvCursorRequest # noqa: PLC0415
        from ..models.find_paths_cursor_request import FindPathsCursorRequest # noqa: PLC0415
        from ..models.graph_cursor_request import GraphCursorRequest # noqa: PLC0415
        from ..models.graph_hierarchy_cursor_request import GraphHierarchyCursorRequest # noqa: PLC0415
        from ..models.neighbourhood_cursor_request import NeighbourhoodCursorRequest # noqa: PLC0415
        from ..models.projection_cursor_request import ProjectionCursorRequest # noqa: PLC0415
        from ..models.subgraph_cursor_request import SubgraphCursorRequest # noqa: PLC0415
        from ..models.traversal_budget import TraversalBudget # noqa: PLC0415
        d = dict(src_dict)
        cursor_type = InnerCursorRequestCursorType(d.pop("cursorType"))




        max_execution_time = d.pop("maxExecutionTime", UNSET)

        profile = d.pop("profile", UNSET)

        def _parse_ontology(data: object) -> None | str | Unset:
            if data is None:
                return data
            if isinstance(data, Unset):
                return data
            return cast(None | str | Unset, data)

        ontology = _parse_ontology(d.pop("ontology", UNSET))


        _include = d.pop("include", UNSET)
        include: CursorRequestBaseInclude | Unset
        if isinstance(_include,  Unset):
            include = UNSET
        else:
            include = CursorRequestBaseInclude(_include)




        _create_page_request = d.pop("createPageRequest", UNSET)
        create_page_request: CreatePageRequest | Unset
        if isinstance(_create_page_request,  Unset):
            create_page_request = UNSET
        else:
            create_page_request = CreatePageRequest.from_dict(_create_page_request)




        consistent = d.pop("consistent", UNSET)

        _budget = d.pop("budget", UNSET)
        budget: TraversalBudget | Unset
        if isinstance(_budget,  Unset):
            budget = UNSET
        else:
            budget = TraversalBudget.from_dict(_budget)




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


        inner_cursor_request = cls(
            cursor_type=cursor_type,
            max_execution_time=max_execution_time,
            profile=profile,
            ontology=ontology,
            include=include,
            create_page_request=create_page_request,
            consistent=consistent,
            budget=budget,
            cursor_request=cursor_request,
        )


        inner_cursor_request.additional_properties = d
        return inner_cursor_request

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
