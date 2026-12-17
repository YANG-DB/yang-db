from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset
from typing import cast

if TYPE_CHECKING:
  from ..models.error import Error





T = TypeVar("T", bound="PutInternalStatisticsProviderRefreshResponse401Type1DataType1")



@_attrs_define
class PutInternalStatisticsProviderRefreshResponse401Type1DataType1:
    """ 
        Attributes:
            error (Error | Unset): An error the engine answers. A refused traversal budget (422) also names the budget, its
                limit and the hop as fields; a neighbourhood too large (maxIds) names the limit and the hop. The text in
                errorDescription is unchanged and stays the reference.
     """

    error: Error | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        from ..models.error import Error # noqa: PLC0415
        error: dict[str, Any] | Unset = UNSET
        if not isinstance(self.error, Unset):
            error = self.error.to_dict()


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if error is not UNSET:
            field_dict["error"] = error

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        from ..models.error import Error # noqa: PLC0415
        d = dict(src_dict)
        _error = d.pop("error", UNSET)
        error: Error | Unset
        if isinstance(_error,  Unset):
            error = UNSET
        else:
            error = Error.from_dict(_error)




        put_internal_statistics_provider_refresh_response_401_type_1_data_type_1 = cls(
            error=error,
        )


        put_internal_statistics_provider_refresh_response_401_type_1_data_type_1.additional_properties = d
        return put_internal_statistics_provider_refresh_response_401_type_1_data_type_1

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
