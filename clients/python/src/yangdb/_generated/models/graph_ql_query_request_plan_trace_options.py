from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.graph_ql_query_request_plan_trace_options_level import GraphQLQueryRequestPlanTraceOptionsLevel
from ..types import UNSET, Unset






T = TypeVar("T", bound="GraphQLQueryRequestPlanTraceOptions")



@_attrs_define
class GraphQLQueryRequestPlanTraceOptions:
    """ 
        Attributes:
            level (GraphQLQueryRequestPlanTraceOptionsLevel | Unset):
     """

    level: GraphQLQueryRequestPlanTraceOptionsLevel | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        level: str | Unset = UNSET
        if not isinstance(self.level, Unset):
            level = self.level.value



        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if level is not UNSET:
            field_dict["level"] = level

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        _level = d.pop("level", UNSET)
        level: GraphQLQueryRequestPlanTraceOptionsLevel | Unset
        if isinstance(_level,  Unset):
            level = UNSET
        else:
            level = GraphQLQueryRequestPlanTraceOptionsLevel(_level)




        graph_ql_query_request_plan_trace_options = cls(
            level=level,
        )


        graph_ql_query_request_plan_trace_options.additional_properties = d
        return graph_ql_query_request_plan_trace_options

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
