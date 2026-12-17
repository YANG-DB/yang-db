from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.create_cursor_request_cursor_type import CreateCursorRequestCursorType
from ..models.create_cursor_request_include import CreateCursorRequestInclude
from ..types import UNSET, Unset
from typing import cast

if TYPE_CHECKING:
  from ..models.create_cursor_request_aggregate import CreateCursorRequestAggregate
  from ..models.create_cursor_request_knn import CreateCursorRequestKnn
  from ..models.create_cursor_request_text import CreateCursorRequestText
  from ..models.create_page_request import CreatePageRequest
  from ..models.subgraph_rank import SubgraphRank
  from ..models.traversal_budget import TraversalBudget





T = TypeVar("T", bound="CreateCursorRequest")



@_attrs_define
class CreateCursorRequest:
    """ 
        Attributes:
            cursor_type (CreateCursorRequestCursorType): Picks the cursor; some types take more fields (e.g. `format` for
                graph cursors)
            max_execution_time (int | Unset): Milliseconds Default: 600000.
            profile (bool | Unset):  Default: False.
            ontology (str | Unset):
            include (CreateCursorRequestInclude | Unset):  Default: CreateCursorRequestInclude.ALL.
            budget (TraversalBudget | Unset): F26: limits on this cursor's traversal. Each lowers the engine's cap
                (fuse.traversal.budget.*), never raises it; left out = the cap
            tag (str | Unset): F29, cursorType neighbourhood: the pattern variable whose reached nodes are the neighbourhood
                (a typed node the query returns)
            text (CreateCursorRequestText | Unset): F29, neighbourhood: a match on field (or a query_string over every field
                when field is left out), inside the neighbourhood
            knn (CreateCursorRequestKnn | Unset): F29, neighbourhood: the k nearest of a knn_vector field among the
                neighbourhood; not with text or aggregate
            aggregate (CreateCursorRequestAggregate | Unset): F29, neighbourhood: the most frequent values of field over the
                neighbourhood's matches, and stats for a number
            max_ids (int | Unset): F29, neighbourhood: lowers the engine's cap (fuse.neighbourhood.maxIds, default 10000) on
                the distinct ids in the filter; past it, budget.onBreach applies
            rank (SubgraphRank | Unset): F25, subgraph cursor only: score each node by spreading activation from the start
                nodes (hop 0 scores 1; each edge outward multiplies by decay and its weight; paths add up) and return nodes best
                first, each with a score. Bad values are refused with 400
            create_page_request (CreatePageRequest | Unset):
     """

    cursor_type: CreateCursorRequestCursorType
    max_execution_time: int | Unset = 600000
    profile: bool | Unset = False
    ontology: str | Unset = UNSET
    include: CreateCursorRequestInclude | Unset = CreateCursorRequestInclude.ALL
    budget: TraversalBudget | Unset = UNSET
    tag: str | Unset = UNSET
    text: CreateCursorRequestText | Unset = UNSET
    knn: CreateCursorRequestKnn | Unset = UNSET
    aggregate: CreateCursorRequestAggregate | Unset = UNSET
    max_ids: int | Unset = UNSET
    rank: SubgraphRank | Unset = UNSET
    create_page_request: CreatePageRequest | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        from ..models.create_cursor_request_aggregate import CreateCursorRequestAggregate # noqa: PLC0415
        from ..models.create_cursor_request_knn import CreateCursorRequestKnn # noqa: PLC0415
        from ..models.create_cursor_request_text import CreateCursorRequestText # noqa: PLC0415
        from ..models.create_page_request import CreatePageRequest # noqa: PLC0415
        from ..models.subgraph_rank import SubgraphRank # noqa: PLC0415
        from ..models.traversal_budget import TraversalBudget # noqa: PLC0415
        cursor_type = self.cursor_type.value

        max_execution_time = self.max_execution_time

        profile = self.profile

        ontology = self.ontology

        include: str | Unset = UNSET
        if not isinstance(self.include, Unset):
            include = self.include.value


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

        rank: dict[str, Any] | Unset = UNSET
        if not isinstance(self.rank, Unset):
            rank = self.rank.to_dict()

        create_page_request: dict[str, Any] | Unset = UNSET
        if not isinstance(self.create_page_request, Unset):
            create_page_request = self.create_page_request.to_dict()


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
        if rank is not UNSET:
            field_dict["rank"] = rank
        if create_page_request is not UNSET:
            field_dict["createPageRequest"] = create_page_request

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        from ..models.create_cursor_request_aggregate import CreateCursorRequestAggregate # noqa: PLC0415
        from ..models.create_cursor_request_knn import CreateCursorRequestKnn # noqa: PLC0415
        from ..models.create_cursor_request_text import CreateCursorRequestText # noqa: PLC0415
        from ..models.create_page_request import CreatePageRequest # noqa: PLC0415
        from ..models.subgraph_rank import SubgraphRank # noqa: PLC0415
        from ..models.traversal_budget import TraversalBudget # noqa: PLC0415
        d = dict(src_dict)
        cursor_type = CreateCursorRequestCursorType(d.pop("cursorType"))




        max_execution_time = d.pop("maxExecutionTime", UNSET)

        profile = d.pop("profile", UNSET)

        ontology = d.pop("ontology", UNSET)

        _include = d.pop("include", UNSET)
        include: CreateCursorRequestInclude | Unset
        if isinstance(_include,  Unset):
            include = UNSET
        else:
            include = CreateCursorRequestInclude(_include)




        _budget = d.pop("budget", UNSET)
        budget: TraversalBudget | Unset
        if isinstance(_budget,  Unset):
            budget = UNSET
        else:
            budget = TraversalBudget.from_dict(_budget)




        tag = d.pop("tag", UNSET)

        _text = d.pop("text", UNSET)
        text: CreateCursorRequestText | Unset
        if isinstance(_text,  Unset):
            text = UNSET
        else:
            text = CreateCursorRequestText.from_dict(_text)




        _knn = d.pop("knn", UNSET)
        knn: CreateCursorRequestKnn | Unset
        if isinstance(_knn,  Unset):
            knn = UNSET
        else:
            knn = CreateCursorRequestKnn.from_dict(_knn)




        _aggregate = d.pop("aggregate", UNSET)
        aggregate: CreateCursorRequestAggregate | Unset
        if isinstance(_aggregate,  Unset):
            aggregate = UNSET
        else:
            aggregate = CreateCursorRequestAggregate.from_dict(_aggregate)




        max_ids = d.pop("maxIds", UNSET)

        _rank = d.pop("rank", UNSET)
        rank: SubgraphRank | Unset
        if isinstance(_rank,  Unset):
            rank = UNSET
        else:
            rank = SubgraphRank.from_dict(_rank)




        _create_page_request = d.pop("createPageRequest", UNSET)
        create_page_request: CreatePageRequest | Unset
        if isinstance(_create_page_request,  Unset):
            create_page_request = UNSET
        else:
            create_page_request = CreatePageRequest.from_dict(_create_page_request)




        create_cursor_request = cls(
            cursor_type=cursor_type,
            max_execution_time=max_execution_time,
            profile=profile,
            ontology=ontology,
            include=include,
            budget=budget,
            tag=tag,
            text=text,
            knn=knn,
            aggregate=aggregate,
            max_ids=max_ids,
            rank=rank,
            create_page_request=create_page_request,
        )


        create_cursor_request.additional_properties = d
        return create_cursor_request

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
