from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.materialized_status_status import MaterializedStatusStatus
from ..types import UNSET, Unset
from typing import cast
import datetime






T = TypeVar("T", bound="MaterializedStatus")



@_attrs_define
class MaterializedStatus:
    """ How the index of a materialized entity stands (F51.3).

        Attributes:
            entity (str): the entity type
            index (str): the index the engine builds; in a query's profile, the index the query read
            status (MaterializedStatusStatus): `none`: not built, or its transform was deleted. `unknown`: OpenSearch could
                not be asked, or did not say.
            last_run (datetime.datetime | Unset): when the last run finished; only with `finished`
            failure (str | Unset): why the last run failed, as OpenSearch recorded it; only with `failed`, and not in a
                profile
     """

    entity: str
    index: str
    status: MaterializedStatusStatus
    last_run: datetime.datetime | Unset = UNSET
    failure: str | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        entity = self.entity

        index = self.index

        status = self.status.value

        last_run: str | Unset = UNSET
        if not isinstance(self.last_run, Unset):
            last_run = self.last_run.isoformat()

        failure = self.failure


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
            "entity": entity,
            "index": index,
            "status": status,
        })
        if last_run is not UNSET:
            field_dict["lastRun"] = last_run
        if failure is not UNSET:
            field_dict["failure"] = failure

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        entity = d.pop("entity")

        index = d.pop("index")

        status = MaterializedStatusStatus(d.pop("status"))




        _last_run = d.pop("lastRun", UNSET)
        last_run: datetime.datetime | Unset
        if isinstance(_last_run,  Unset):
            last_run = UNSET
        else:
            last_run = datetime.datetime.fromisoformat(_last_run)




        failure = d.pop("failure", UNSET)

        materialized_status = cls(
            entity=entity,
            index=index,
            status=status,
            last_run=last_run,
            failure=failure,
        )


        materialized_status.additional_properties = d
        return materialized_status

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
