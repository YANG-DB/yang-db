from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.yangdb_query_profile_call import YANGDBQueryProfileCall
from ..types import UNSET, Unset
from typing import cast
from typing import Literal, cast

if TYPE_CHECKING:
  from ..models.materialized_status import MaterializedStatus
  from ..models.query_profile_step import QueryProfileStep
  from ..models.yangdb_query_profile_planner import YANGDBQueryProfilePlanner
  from ..models.yangdb_query_profile_totals import YANGDBQueryProfileTotals
  from ..models.yangdb_query_profile_unattributed import YANGDBQueryProfileUnattributed





T = TypeVar("T", bound="YANGDBQueryProfile")



@_attrs_define
class YANGDBQueryProfile:
    """ The `profile` field of the response when `profile=true` (F3). Same schema as docs/spec/profile.schema.json.

        Attributes:
            version (Literal[1]):
            call (YANGDBQueryProfileCall):
            query_id (str):
            execute_ms (float):
            steps (list[QueryProfileStep]):
            unattributed (YANGDBQueryProfileUnattributed):
            totals (YANGDBQueryProfileTotals):
            cursor_id (str | Unset):
            page_id (str | Unset):
            translate_ms (float | Unset):
            rewrite_ms (float | Unset):
            plan_ms (float | Unset):
            rows_ms (float | Unset):
            planner (YANGDBQueryProfilePlanner | Unset):
            inner (list[YANGDBQueryProfile] | Unset):
            materialized (list[MaterializedStatus] | Unset): How old each materialized entity of the ontology is (F51.3);
                absent when there is none, or the feature is off.
     """

    version: Literal[1]
    call: YANGDBQueryProfileCall
    query_id: str
    execute_ms: float
    steps: list[QueryProfileStep]
    unattributed: YANGDBQueryProfileUnattributed
    totals: YANGDBQueryProfileTotals
    cursor_id: str | Unset = UNSET
    page_id: str | Unset = UNSET
    translate_ms: float | Unset = UNSET
    rewrite_ms: float | Unset = UNSET
    plan_ms: float | Unset = UNSET
    rows_ms: float | Unset = UNSET
    planner: YANGDBQueryProfilePlanner | Unset = UNSET
    inner: list[YANGDBQueryProfile] | Unset = UNSET
    materialized: list[MaterializedStatus] | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        from ..models.materialized_status import MaterializedStatus # noqa: PLC0415
        from ..models.query_profile_step import QueryProfileStep # noqa: PLC0415
        from ..models.yangdb_query_profile_planner import YANGDBQueryProfilePlanner # noqa: PLC0415
        from ..models.yangdb_query_profile_totals import YANGDBQueryProfileTotals # noqa: PLC0415
        from ..models.yangdb_query_profile_unattributed import YANGDBQueryProfileUnattributed # noqa: PLC0415
        version = self.version

        call = self.call.value

        query_id = self.query_id

        execute_ms = self.execute_ms

        steps = []
        for steps_item_data in self.steps:
            steps_item = steps_item_data.to_dict()
            steps.append(steps_item)



        unattributed = self.unattributed.to_dict()

        totals = self.totals.to_dict()

        cursor_id = self.cursor_id

        page_id = self.page_id

        translate_ms = self.translate_ms

        rewrite_ms = self.rewrite_ms

        plan_ms = self.plan_ms

        rows_ms = self.rows_ms

        planner: dict[str, Any] | Unset = UNSET
        if not isinstance(self.planner, Unset):
            planner = self.planner.to_dict()

        inner: list[dict[str, Any]] | Unset = UNSET
        if not isinstance(self.inner, Unset):
            inner = []
            for inner_item_data in self.inner:
                inner_item = inner_item_data.to_dict()
                inner.append(inner_item)



        materialized: list[dict[str, Any]] | Unset = UNSET
        if not isinstance(self.materialized, Unset):
            materialized = []
            for materialized_item_data in self.materialized:
                materialized_item = materialized_item_data.to_dict()
                materialized.append(materialized_item)




        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
            "version": version,
            "call": call,
            "queryId": query_id,
            "executeMs": execute_ms,
            "steps": steps,
            "unattributed": unattributed,
            "totals": totals,
        })
        if cursor_id is not UNSET:
            field_dict["cursorId"] = cursor_id
        if page_id is not UNSET:
            field_dict["pageId"] = page_id
        if translate_ms is not UNSET:
            field_dict["translateMs"] = translate_ms
        if rewrite_ms is not UNSET:
            field_dict["rewriteMs"] = rewrite_ms
        if plan_ms is not UNSET:
            field_dict["planMs"] = plan_ms
        if rows_ms is not UNSET:
            field_dict["rowsMs"] = rows_ms
        if planner is not UNSET:
            field_dict["planner"] = planner
        if inner is not UNSET:
            field_dict["inner"] = inner
        if materialized is not UNSET:
            field_dict["materialized"] = materialized

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        from ..models.materialized_status import MaterializedStatus # noqa: PLC0415
        from ..models.query_profile_step import QueryProfileStep # noqa: PLC0415
        from ..models.yangdb_query_profile_planner import YANGDBQueryProfilePlanner # noqa: PLC0415
        from ..models.yangdb_query_profile_totals import YANGDBQueryProfileTotals # noqa: PLC0415
        from ..models.yangdb_query_profile_unattributed import YANGDBQueryProfileUnattributed # noqa: PLC0415
        d = dict(src_dict)
        version = cast(Literal[1] , d.pop("version"))
        if version != 1:
            raise ValueError(f"version must match const 1, got '{version}'")

        call = YANGDBQueryProfileCall(d.pop("call"))




        query_id = d.pop("queryId")

        execute_ms = d.pop("executeMs")

        steps = []
        _steps = d.pop("steps")
        for steps_item_data in (_steps):
            steps_item = QueryProfileStep.from_dict(steps_item_data)



            steps.append(steps_item)


        unattributed = YANGDBQueryProfileUnattributed.from_dict(d.pop("unattributed"))




        totals = YANGDBQueryProfileTotals.from_dict(d.pop("totals"))




        cursor_id = d.pop("cursorId", UNSET)

        page_id = d.pop("pageId", UNSET)

        translate_ms = d.pop("translateMs", UNSET)

        rewrite_ms = d.pop("rewriteMs", UNSET)

        plan_ms = d.pop("planMs", UNSET)

        rows_ms = d.pop("rowsMs", UNSET)

        _planner = d.pop("planner", UNSET)
        planner: YANGDBQueryProfilePlanner | Unset
        if isinstance(_planner,  Unset):
            planner = UNSET
        else:
            planner = YANGDBQueryProfilePlanner.from_dict(_planner)




        _inner = d.pop("inner", UNSET)
        inner: list[YANGDBQueryProfile] | Unset = UNSET
        if _inner is not UNSET:
            inner = []
            for inner_item_data in _inner:
                inner_item = YANGDBQueryProfile.from_dict(inner_item_data)



                inner.append(inner_item)


        _materialized = d.pop("materialized", UNSET)
        materialized: list[MaterializedStatus] | Unset = UNSET
        if _materialized is not UNSET:
            materialized = []
            for materialized_item_data in _materialized:
                materialized_item = MaterializedStatus.from_dict(materialized_item_data)



                materialized.append(materialized_item)


        yangdb_query_profile = cls(
            version=version,
            call=call,
            query_id=query_id,
            execute_ms=execute_ms,
            steps=steps,
            unattributed=unattributed,
            totals=totals,
            cursor_id=cursor_id,
            page_id=page_id,
            translate_ms=translate_ms,
            rewrite_ms=rewrite_ms,
            plan_ms=plan_ms,
            rows_ms=rows_ms,
            planner=planner,
            inner=inner,
            materialized=materialized,
        )


        yangdb_query_profile.additional_properties = d
        return yangdb_query_profile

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
