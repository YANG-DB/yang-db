from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.table_query_result_result_type import TableQueryResultResultType
from ..types import UNSET, Unset
from typing import cast

if TYPE_CHECKING:
  from ..models.budget_breach import BudgetBreach





T = TypeVar("T", bound="TableQueryResult")



@_attrs_define
class TableQueryResult:
    """ F18: the page data of a Cypher `RETURN` with `count`, `sum`, `avg`, `min` or `max`: named columns and rows of plain
    values

        Example:
            {'resultType': 'table', 'columns': ['d.color', 'dragons'], 'rows': [['GRAY', 137], ['BLUE', 136]]}

        Attributes:
            result_type (TableQueryResultResultType):
            columns (list[str]):
            rows (list[list[Any]]): one array per group, in column order; a missing value is null
            query_id (str | Unset):
            cursor_id (str | Unset):
            timestamp (int | Unset):
            truncated (BudgetBreach | Unset): The `truncated` field of a result that a limit cut short
     """

    result_type: TableQueryResultResultType
    columns: list[str]
    rows: list[list[Any]]
    query_id: str | Unset = UNSET
    cursor_id: str | Unset = UNSET
    timestamp: int | Unset = UNSET
    truncated: BudgetBreach | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        from ..models.budget_breach import BudgetBreach # noqa: PLC0415
        result_type = self.result_type.value

        columns = self.columns



        rows = []
        for rows_item_data in self.rows:
            rows_item = rows_item_data


            rows.append(rows_item)



        query_id = self.query_id

        cursor_id = self.cursor_id

        timestamp = self.timestamp

        truncated: dict[str, Any] | Unset = UNSET
        if not isinstance(self.truncated, Unset):
            truncated = self.truncated.to_dict()


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
            "resultType": result_type,
            "columns": columns,
            "rows": rows,
        })
        if query_id is not UNSET:
            field_dict["queryId"] = query_id
        if cursor_id is not UNSET:
            field_dict["cursorId"] = cursor_id
        if timestamp is not UNSET:
            field_dict["timestamp"] = timestamp
        if truncated is not UNSET:
            field_dict["truncated"] = truncated

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        from ..models.budget_breach import BudgetBreach # noqa: PLC0415
        d = dict(src_dict)
        result_type = TableQueryResultResultType(d.pop("resultType"))




        columns = cast(list[str], d.pop("columns"))


        rows = []
        _rows = d.pop("rows")
        for rows_item_data in (_rows):
            rows_item = cast(list[Any], rows_item_data)

            rows.append(rows_item)


        query_id = d.pop("queryId", UNSET)

        cursor_id = d.pop("cursorId", UNSET)

        timestamp = d.pop("timestamp", UNSET)

        _truncated = d.pop("truncated", UNSET)
        truncated: BudgetBreach | Unset
        if isinstance(_truncated,  Unset):
            truncated = UNSET
        else:
            truncated = BudgetBreach.from_dict(_truncated)




        table_query_result = cls(
            result_type=result_type,
            columns=columns,
            rows=rows,
            query_id=query_id,
            cursor_id=cursor_id,
            timestamp=timestamp,
            truncated=truncated,
        )


        table_query_result.additional_properties = d
        return table_query_result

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
