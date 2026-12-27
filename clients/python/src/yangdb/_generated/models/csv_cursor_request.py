from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.csv_cursor_request_cursor_type import CsvCursorRequestCursorType
from ..models.cursor_request_base_include import CursorRequestBaseInclude
from ..types import UNSET, Unset
from typing import cast

if TYPE_CHECKING:
  from ..models.create_page_request import CreatePageRequest
  from ..models.csv_element import CsvElement
  from ..models.traversal_budget import TraversalBudget





T = TypeVar("T", bound="CsvCursorRequest")



@_attrs_define
class CsvCursorRequest:
    """ Rows, one column per element; with no elements, the query's RETURN decides the columns.

        Attributes:
            cursor_type (CsvCursorRequestCursorType):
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
            csv_elements (list[CsvElement] | None | Unset):
            with_headers (bool | Unset):  Default: True.
     """

    cursor_type: CsvCursorRequestCursorType
    max_execution_time: int | Unset = 600000
    profile: bool | Unset = False
    ontology: None | str | Unset = UNSET
    include: CursorRequestBaseInclude | Unset = CursorRequestBaseInclude.ALL
    create_page_request: CreatePageRequest | Unset = UNSET
    consistent: bool | Unset = UNSET
    budget: TraversalBudget | Unset = UNSET
    csv_elements: list[CsvElement] | None | Unset = UNSET
    with_headers: bool | Unset = True
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        from ..models.create_page_request import CreatePageRequest # noqa: PLC0415
        from ..models.csv_element import CsvElement # noqa: PLC0415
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

        csv_elements: list[dict[str, Any]] | None | Unset
        if isinstance(self.csv_elements, Unset):
            csv_elements = UNSET
        elif isinstance(self.csv_elements, list):
            csv_elements = []
            for csv_elements_type_0_item_data in self.csv_elements:
                csv_elements_type_0_item = csv_elements_type_0_item_data.to_dict()
                csv_elements.append(csv_elements_type_0_item)


        else:
            csv_elements = self.csv_elements

        with_headers = self.with_headers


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
        if csv_elements is not UNSET:
            field_dict["csvElements"] = csv_elements
        if with_headers is not UNSET:
            field_dict["withHeaders"] = with_headers

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        from ..models.create_page_request import CreatePageRequest # noqa: PLC0415
        from ..models.csv_element import CsvElement # noqa: PLC0415
        from ..models.traversal_budget import TraversalBudget # noqa: PLC0415
        d = dict(src_dict)
        cursor_type = CsvCursorRequestCursorType(d.pop("cursorType"))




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




        def _parse_csv_elements(data: object) -> list[CsvElement] | None | Unset:
            if data is None:
                return data
            if isinstance(data, Unset):
                return data
            try:
                if not isinstance(data, list):
                    raise TypeError()
                csv_elements_type_0 = []
                _csv_elements_type_0 = data
                for csv_elements_type_0_item_data in (_csv_elements_type_0):
                    csv_elements_type_0_item = CsvElement.from_dict(csv_elements_type_0_item_data)



                    csv_elements_type_0.append(csv_elements_type_0_item)

                return csv_elements_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            return cast(list[CsvElement] | None | Unset, data)

        csv_elements = _parse_csv_elements(d.pop("csvElements", UNSET))


        with_headers = d.pop("withHeaders", UNSET)

        csv_cursor_request = cls(
            cursor_type=cursor_type,
            max_execution_time=max_execution_time,
            profile=profile,
            ontology=ontology,
            include=include,
            create_page_request=create_page_request,
            consistent=consistent,
            budget=budget,
            csv_elements=csv_elements,
            with_headers=with_headers,
        )


        csv_cursor_request.additional_properties = d
        return csv_cursor_request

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
