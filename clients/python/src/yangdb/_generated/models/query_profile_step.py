from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from typing import cast

if TYPE_CHECKING:
  from ..models.query_profile_requests import QueryProfileRequests
  from ..models.query_profile_step_asg import QueryProfileStepAsg





T = TypeVar("T", bound="QueryProfileStep")



@_attrs_define
class QueryProfileStep:
    """ 
        Attributes:
            step (int):
            asg (QueryProfileStepAsg):
            plan_op (str):
            requests (QueryProfileRequests):
            hits (int):
            total_hits (int):
            ms (float):
            opensearch_ms (float):
            estimate (float | None):
            actual (int):
            ratio (float | None):
     """

    step: int
    asg: QueryProfileStepAsg
    plan_op: str
    requests: QueryProfileRequests
    hits: int
    total_hits: int
    ms: float
    opensearch_ms: float
    estimate: float | None
    actual: int
    ratio: float | None
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        from ..models.query_profile_requests import QueryProfileRequests # noqa: PLC0415
        from ..models.query_profile_step_asg import QueryProfileStepAsg # noqa: PLC0415
        step = self.step

        asg = self.asg.to_dict()

        plan_op = self.plan_op

        requests = self.requests.to_dict()

        hits = self.hits

        total_hits = self.total_hits

        ms = self.ms

        opensearch_ms = self.opensearch_ms

        estimate: float | None
        estimate = self.estimate

        actual = self.actual

        ratio: float | None
        ratio = self.ratio


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
            "step": step,
            "asg": asg,
            "planOp": plan_op,
            "requests": requests,
            "hits": hits,
            "totalHits": total_hits,
            "ms": ms,
            "opensearchMs": opensearch_ms,
            "estimate": estimate,
            "actual": actual,
            "ratio": ratio,
        })

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        from ..models.query_profile_requests import QueryProfileRequests # noqa: PLC0415
        from ..models.query_profile_step_asg import QueryProfileStepAsg # noqa: PLC0415
        d = dict(src_dict)
        step = d.pop("step")

        asg = QueryProfileStepAsg.from_dict(d.pop("asg"))




        plan_op = d.pop("planOp")

        requests = QueryProfileRequests.from_dict(d.pop("requests"))




        hits = d.pop("hits")

        total_hits = d.pop("totalHits")

        ms = d.pop("ms")

        opensearch_ms = d.pop("opensearchMs")

        def _parse_estimate(data: object) -> float | None:
            if data is None:
                return data
            return cast(float | None, data)

        estimate = _parse_estimate(d.pop("estimate"))


        actual = d.pop("actual")

        def _parse_ratio(data: object) -> float | None:
            if data is None:
                return data
            return cast(float | None, data)

        ratio = _parse_ratio(d.pop("ratio"))


        query_profile_step = cls(
            step=step,
            asg=asg,
            plan_op=plan_op,
            requests=requests,
            hits=hits,
            total_hits=total_hits,
            ms=ms,
            opensearch_ms=opensearch_ms,
            estimate=estimate,
            actual=actual,
            ratio=ratio,
        )


        query_profile_step.additional_properties = d
        return query_profile_step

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
