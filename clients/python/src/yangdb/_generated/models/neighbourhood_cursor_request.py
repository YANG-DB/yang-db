from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.cursor_request_base_include import CursorRequestBaseInclude
from ..models.neighbourhood_cursor_request_cursor_type import NeighbourhoodCursorRequestCursorType
from ..types import UNSET, Unset
from typing import cast

if TYPE_CHECKING:
  from ..models.create_page_request import CreatePageRequest
  from ..models.neighbourhood_cursor_request_aggregate import NeighbourhoodCursorRequestAggregate
  from ..models.neighbourhood_cursor_request_knn import NeighbourhoodCursorRequestKnn
  from ..models.neighbourhood_cursor_request_text import NeighbourhoodCursorRequestText
  from ..models.traversal_budget import TraversalBudget





T = TypeVar("T", bound="NeighbourhoodCursorRequest")



@_attrs_define
class NeighbourhoodCursorRequest:
    """ F29: a search inside the nodes a pattern variable reached.

        Attributes:
            cursor_type (NeighbourhoodCursorRequestCursorType):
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
            tag (str | Unset): F29, cursorType neighbourhood: the pattern variable whose reached nodes are the neighbourhood
                (a typed node the query returns)
            text (NeighbourhoodCursorRequestText | Unset): F29, neighbourhood: a match on field (or a query_string over
                every field when field is left out), inside the neighbourhood
            knn (NeighbourhoodCursorRequestKnn | Unset): F29, neighbourhood: the k nearest of a knn_vector field among the
                neighbourhood; not with text or aggregate
            aggregate (NeighbourhoodCursorRequestAggregate | Unset): F29, neighbourhood: the most frequent values of field
                over the neighbourhood's matches, and stats for a number
            max_ids (int | Unset): F29, neighbourhood: lowers the engine's cap (fuse.neighbourhood.maxIds, default 10000) on
                the distinct ids in the filter; past it, budget.onBreach applies
     """

    cursor_type: NeighbourhoodCursorRequestCursorType
    max_execution_time: int | Unset = 600000
    profile: bool | Unset = False
    ontology: None | str | Unset = UNSET
    include: CursorRequestBaseInclude | Unset = CursorRequestBaseInclude.ALL
    create_page_request: CreatePageRequest | Unset = UNSET
    consistent: bool | Unset = UNSET
    budget: TraversalBudget | Unset = UNSET
    tag: str | Unset = UNSET
    text: NeighbourhoodCursorRequestText | Unset = UNSET
    knn: NeighbourhoodCursorRequestKnn | Unset = UNSET
    aggregate: NeighbourhoodCursorRequestAggregate | Unset = UNSET
    max_ids: int | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        from ..models.create_page_request import CreatePageRequest # noqa: PLC0415
        from ..models.neighbourhood_cursor_request_aggregate import NeighbourhoodCursorRequestAggregate # noqa: PLC0415
        from ..models.neighbourhood_cursor_request_knn import NeighbourhoodCursorRequestKnn # noqa: PLC0415
        from ..models.neighbourhood_cursor_request_text import NeighbourhoodCursorRequestText # noqa: PLC0415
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

        tag = self.tag

        text: dict[str, Any] | Unset = UNSET
        if not isinstance(self.text, Unset):
            text = self.text.to_dict()

        knn: dict[str, Any] | Unset = UNSET
        if not isinstance(self.knn, Unset):
            knn = self.knn.to_dict()

        aggregate: dict[str, Any] | Unset = UNSET
        if not isinstance(self.aggregate, Unset):
            aggregate = self.aggregate.to_dict()

        max_ids = self.max_ids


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
        if tag is not UNSET:
            field_dict["tag"] = tag
        if text is not UNSET:
            field_dict["text"] = text
        if knn is not UNSET:
            field_dict["knn"] = knn
        if aggregate is not UNSET:
            field_dict["aggregate"] = aggregate
        if max_ids is not UNSET:
            field_dict["maxIds"] = max_ids

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        from ..models.create_page_request import CreatePageRequest # noqa: PLC0415
        from ..models.neighbourhood_cursor_request_aggregate import NeighbourhoodCursorRequestAggregate # noqa: PLC0415
        from ..models.neighbourhood_cursor_request_knn import NeighbourhoodCursorRequestKnn # noqa: PLC0415
        from ..models.neighbourhood_cursor_request_text import NeighbourhoodCursorRequestText # noqa: PLC0415
        from ..models.traversal_budget import TraversalBudget # noqa: PLC0415
        d = dict(src_dict)
        cursor_type = NeighbourhoodCursorRequestCursorType(d.pop("cursorType"))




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




        tag = d.pop("tag", UNSET)

        _text = d.pop("text", UNSET)
        text: NeighbourhoodCursorRequestText | Unset
        if isinstance(_text,  Unset):
            text = UNSET
        else:
            text = NeighbourhoodCursorRequestText.from_dict(_text)




        _knn = d.pop("knn", UNSET)
        knn: NeighbourhoodCursorRequestKnn | Unset
        if isinstance(_knn,  Unset):
            knn = UNSET
        else:
            knn = NeighbourhoodCursorRequestKnn.from_dict(_knn)




        _aggregate = d.pop("aggregate", UNSET)
        aggregate: NeighbourhoodCursorRequestAggregate | Unset
        if isinstance(_aggregate,  Unset):
            aggregate = UNSET
        else:
            aggregate = NeighbourhoodCursorRequestAggregate.from_dict(_aggregate)




        max_ids = d.pop("maxIds", UNSET)

        neighbourhood_cursor_request = cls(
            cursor_type=cursor_type,
            max_execution_time=max_execution_time,
            profile=profile,
            ontology=ontology,
            include=include,
            create_page_request=create_page_request,
            consistent=consistent,
            budget=budget,
            tag=tag,
            text=text,
            knn=knn,
            aggregate=aggregate,
            max_ids=max_ids,
        )


        neighbourhood_cursor_request.additional_properties = d
        return neighbourhood_cursor_request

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
