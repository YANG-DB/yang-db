from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.cypher_query_request_query_type import CypherQueryRequestQueryType
from ..models.cypher_query_request_storage_type import CypherQueryRequestStorageType
from ..types import UNSET, Unset
from typing import cast

if TYPE_CHECKING:
  from ..models.create_cursor_request import CreateCursorRequest
  from ..models.cypher_query_request_parameters import CypherQueryRequestParameters
  from ..models.cypher_query_request_plan_trace_options import CypherQueryRequestPlanTraceOptions





T = TypeVar("T", bound="CypherQueryRequest")



@_attrs_define
class CypherQueryRequest:
    """ 
        Example:
            {'id': '1', 'name': 'Q1', 'ontology': 'Dragons', 'query': 'Match (p1:Person)-[o:Own]->(d2:Dragon )  return *',
                'type': 'cypher'}

        Attributes:
            id (str):
            query (str): cypher query text
            name (str | Unset):
            type_ (str | Unset): Query language Default: 'cypher'.
            ontology (str | Unset): Ontology name (V1 queries also name it in `query.ont`)
            create_cursor_request (CreateCursorRequest | Unset):
            storage_type (CypherQueryRequestStorageType | Unset):  Default: CypherQueryRequestStorageType.VALUE_0.
            query_type (CypherQueryRequestQueryType | Unset):  Default: CypherQueryRequestQueryType.CONCRETE.
            ttl (int | Unset):
            search_plan (bool | Unset):  Default: True.
            plan_trace_options (CypherQueryRequestPlanTraceOptions | Unset):
            parameters (CypherQueryRequestParameters | Unset): Values for the `$name` parameters of the query text, by name;
                a knn vector goes here too (a list of numbers).
     """

    id: str
    query: str
    name: str | Unset = UNSET
    type_: str | Unset = 'cypher'
    ontology: str | Unset = UNSET
    create_cursor_request: CreateCursorRequest | Unset = UNSET
    storage_type: CypherQueryRequestStorageType | Unset = CypherQueryRequestStorageType.VALUE_0
    query_type: CypherQueryRequestQueryType | Unset = CypherQueryRequestQueryType.CONCRETE
    ttl: int | Unset = UNSET
    search_plan: bool | Unset = True
    plan_trace_options: CypherQueryRequestPlanTraceOptions | Unset = UNSET
    parameters: CypherQueryRequestParameters | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        from ..models.create_cursor_request import CreateCursorRequest # noqa: PLC0415
        from ..models.cypher_query_request_parameters import CypherQueryRequestParameters # noqa: PLC0415
        from ..models.cypher_query_request_plan_trace_options import CypherQueryRequestPlanTraceOptions # noqa: PLC0415
        id = self.id

        query = self.query

        name = self.name

        type_ = self.type_

        ontology = self.ontology

        create_cursor_request: dict[str, Any] | Unset = UNSET
        if not isinstance(self.create_cursor_request, Unset):
            create_cursor_request = self.create_cursor_request.to_dict()

        storage_type: str | Unset = UNSET
        if not isinstance(self.storage_type, Unset):
            storage_type = self.storage_type.value


        query_type: str | Unset = UNSET
        if not isinstance(self.query_type, Unset):
            query_type = self.query_type.value


        ttl = self.ttl

        search_plan = self.search_plan

        plan_trace_options: dict[str, Any] | Unset = UNSET
        if not isinstance(self.plan_trace_options, Unset):
            plan_trace_options = self.plan_trace_options.to_dict()

        parameters: dict[str, Any] | Unset = UNSET
        if not isinstance(self.parameters, Unset):
            parameters = self.parameters.to_dict()


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
            "id": id,
            "query": query,
        })
        if name is not UNSET:
            field_dict["name"] = name
        if type_ is not UNSET:
            field_dict["type"] = type_
        if ontology is not UNSET:
            field_dict["ontology"] = ontology
        if create_cursor_request is not UNSET:
            field_dict["createCursorRequest"] = create_cursor_request
        if storage_type is not UNSET:
            field_dict["storageType"] = storage_type
        if query_type is not UNSET:
            field_dict["queryType"] = query_type
        if ttl is not UNSET:
            field_dict["ttl"] = ttl
        if search_plan is not UNSET:
            field_dict["searchPlan"] = search_plan
        if plan_trace_options is not UNSET:
            field_dict["planTraceOptions"] = plan_trace_options
        if parameters is not UNSET:
            field_dict["parameters"] = parameters

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        from ..models.create_cursor_request import CreateCursorRequest # noqa: PLC0415
        from ..models.cypher_query_request_parameters import CypherQueryRequestParameters # noqa: PLC0415
        from ..models.cypher_query_request_plan_trace_options import CypherQueryRequestPlanTraceOptions # noqa: PLC0415
        d = dict(src_dict)
        id = d.pop("id")

        query = d.pop("query")

        name = d.pop("name", UNSET)

        type_ = d.pop("type", UNSET)

        ontology = d.pop("ontology", UNSET)

        _create_cursor_request = d.pop("createCursorRequest", UNSET)
        create_cursor_request: CreateCursorRequest | Unset
        if isinstance(_create_cursor_request,  Unset):
            create_cursor_request = UNSET
        else:
            create_cursor_request = CreateCursorRequest.from_dict(_create_cursor_request)




        _storage_type = d.pop("storageType", UNSET)
        storage_type: CypherQueryRequestStorageType | Unset
        if isinstance(_storage_type,  Unset):
            storage_type = UNSET
        else:
            storage_type = CypherQueryRequestStorageType(_storage_type)




        _query_type = d.pop("queryType", UNSET)
        query_type: CypherQueryRequestQueryType | Unset
        if isinstance(_query_type,  Unset):
            query_type = UNSET
        else:
            query_type = CypherQueryRequestQueryType(_query_type)




        ttl = d.pop("ttl", UNSET)

        search_plan = d.pop("searchPlan", UNSET)

        _plan_trace_options = d.pop("planTraceOptions", UNSET)
        plan_trace_options: CypherQueryRequestPlanTraceOptions | Unset
        if isinstance(_plan_trace_options,  Unset):
            plan_trace_options = UNSET
        else:
            plan_trace_options = CypherQueryRequestPlanTraceOptions.from_dict(_plan_trace_options)




        _parameters = d.pop("parameters", UNSET)
        parameters: CypherQueryRequestParameters | Unset
        if isinstance(_parameters,  Unset):
            parameters = UNSET
        else:
            parameters = CypherQueryRequestParameters.from_dict(_parameters)




        cypher_query_request = cls(
            id=id,
            query=query,
            name=name,
            type_=type_,
            ontology=ontology,
            create_cursor_request=create_cursor_request,
            storage_type=storage_type,
            query_type=query_type,
            ttl=ttl,
            search_plan=search_plan,
            plan_trace_options=plan_trace_options,
            parameters=parameters,
        )


        cypher_query_request.additional_properties = d
        return cypher_query_request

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
