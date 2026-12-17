from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.query_request_query_type import QueryRequestQueryType
from ..models.query_request_storage_type import QueryRequestStorageType
from ..types import UNSET, Unset
from typing import cast

if TYPE_CHECKING:
  from ..models.create_cursor_request import CreateCursorRequest
  from ..models.execute_stored_query_request_execution_params_item import ExecuteStoredQueryRequestExecutionParamsItem
  from ..models.execute_stored_query_request_parameters_item import ExecuteStoredQueryRequestParametersItem
  from ..models.query_request_plan_trace_options import QueryRequestPlanTraceOptions
  from ..models.yang_dbv1_query import YangDBV1Query





T = TypeVar("T", bound="ExecuteStoredQueryRequest")



@_attrs_define
class ExecuteStoredQueryRequest:
    """ 
        Attributes:
            id (str):
            query (YangDBV1Query): A V1 query: the body of POST /query/v1 (JSON Schema also served at `GET
                /query/v1/schema`, docs/spec/v1 in the repository). Wire format of a V1 query, the body of POST /fuse/query/v1.
                A query is a flat list of elements; elements refer to each other by eNum through 'next' and 'b'. The core
                element types are specified in full and reject unknown fields (the engine silently ignores them). Element and
                constraint types outside the core are accepted as 'extension' types with an open shape. Rules a JSON Schema
                cannot express (references point at existing eNums, eNums are unique, no cycles, entities and relations
                alternate, names exist in the ontology) are in docs/spec/v1/README.md.
            name (str | Unset):
            type_ (str | Unset): Query language Default: 'v1'.
            ontology (str | Unset): Ontology name (V1 queries also name it in `query.ont`)
            create_cursor_request (CreateCursorRequest | Unset):
            storage_type (QueryRequestStorageType | Unset):  Default: QueryRequestStorageType.VALUE_0.
            query_type (QueryRequestQueryType | Unset):  Default: QueryRequestQueryType.CONCRETE.
            ttl (int | Unset):
            search_plan (bool | Unset):  Default: True.
            plan_trace_options (QueryRequestPlanTraceOptions | Unset):
            parameters (list[ExecuteStoredQueryRequestParametersItem] | Unset):
            execution_params (list[ExecuteStoredQueryRequestExecutionParamsItem] | Unset):
     """

    id: str
    query: YangDBV1Query
    name: str | Unset = UNSET
    type_: str | Unset = 'v1'
    ontology: str | Unset = UNSET
    create_cursor_request: CreateCursorRequest | Unset = UNSET
    storage_type: QueryRequestStorageType | Unset = QueryRequestStorageType.VALUE_0
    query_type: QueryRequestQueryType | Unset = QueryRequestQueryType.CONCRETE
    ttl: int | Unset = UNSET
    search_plan: bool | Unset = True
    plan_trace_options: QueryRequestPlanTraceOptions | Unset = UNSET
    parameters: list[ExecuteStoredQueryRequestParametersItem] | Unset = UNSET
    execution_params: list[ExecuteStoredQueryRequestExecutionParamsItem] | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        from ..models.create_cursor_request import CreateCursorRequest # noqa: PLC0415
        from ..models.execute_stored_query_request_execution_params_item import ExecuteStoredQueryRequestExecutionParamsItem # noqa: PLC0415
        from ..models.execute_stored_query_request_parameters_item import ExecuteStoredQueryRequestParametersItem # noqa: PLC0415
        from ..models.query_request_plan_trace_options import QueryRequestPlanTraceOptions # noqa: PLC0415
        from ..models.yang_dbv1_query import YangDBV1Query # noqa: PLC0415
        id = self.id

        query = self.query.to_dict()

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

        parameters: list[dict[str, Any]] | Unset = UNSET
        if not isinstance(self.parameters, Unset):
            parameters = []
            for parameters_item_data in self.parameters:
                parameters_item = parameters_item_data.to_dict()
                parameters.append(parameters_item)



        execution_params: list[dict[str, Any]] | Unset = UNSET
        if not isinstance(self.execution_params, Unset):
            execution_params = []
            for execution_params_item_data in self.execution_params:
                execution_params_item = execution_params_item_data.to_dict()
                execution_params.append(execution_params_item)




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
        if execution_params is not UNSET:
            field_dict["executionParams"] = execution_params

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        from ..models.create_cursor_request import CreateCursorRequest # noqa: PLC0415
        from ..models.execute_stored_query_request_execution_params_item import ExecuteStoredQueryRequestExecutionParamsItem # noqa: PLC0415
        from ..models.execute_stored_query_request_parameters_item import ExecuteStoredQueryRequestParametersItem # noqa: PLC0415
        from ..models.query_request_plan_trace_options import QueryRequestPlanTraceOptions # noqa: PLC0415
        from ..models.yang_dbv1_query import YangDBV1Query # noqa: PLC0415
        d = dict(src_dict)
        id = d.pop("id")

        query = YangDBV1Query.from_dict(d.pop("query"))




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
        storage_type: QueryRequestStorageType | Unset
        if isinstance(_storage_type,  Unset):
            storage_type = UNSET
        else:
            storage_type = QueryRequestStorageType(_storage_type)




        _query_type = d.pop("queryType", UNSET)
        query_type: QueryRequestQueryType | Unset
        if isinstance(_query_type,  Unset):
            query_type = UNSET
        else:
            query_type = QueryRequestQueryType(_query_type)




        ttl = d.pop("ttl", UNSET)

        search_plan = d.pop("searchPlan", UNSET)

        _plan_trace_options = d.pop("planTraceOptions", UNSET)
        plan_trace_options: QueryRequestPlanTraceOptions | Unset
        if isinstance(_plan_trace_options,  Unset):
            plan_trace_options = UNSET
        else:
            plan_trace_options = QueryRequestPlanTraceOptions.from_dict(_plan_trace_options)




        _parameters = d.pop("parameters", UNSET)
        parameters: list[ExecuteStoredQueryRequestParametersItem] | Unset = UNSET
        if _parameters is not UNSET:
            parameters = []
            for parameters_item_data in _parameters:
                parameters_item = ExecuteStoredQueryRequestParametersItem.from_dict(parameters_item_data)



                parameters.append(parameters_item)


        _execution_params = d.pop("executionParams", UNSET)
        execution_params: list[ExecuteStoredQueryRequestExecutionParamsItem] | Unset = UNSET
        if _execution_params is not UNSET:
            execution_params = []
            for execution_params_item_data in _execution_params:
                execution_params_item = ExecuteStoredQueryRequestExecutionParamsItem.from_dict(execution_params_item_data)



                execution_params.append(execution_params_item)


        execute_stored_query_request = cls(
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
            execution_params=execution_params,
        )


        execute_stored_query_request.additional_properties = d
        return execute_stored_query_request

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
