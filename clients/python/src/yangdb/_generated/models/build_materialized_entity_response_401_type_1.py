from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset
from typing import cast

if TYPE_CHECKING:
  from ..models.build_materialized_entity_response_401_type_1_data_type_1 import BuildMaterializedEntityResponse401Type1DataType1
  from ..models.build_materialized_entity_response_401_type_1_error import BuildMaterializedEntityResponse401Type1Error
  from ..models.error import Error





T = TypeVar("T", bound="BuildMaterializedEntityResponse401Type1")



@_attrs_define
class BuildMaterializedEntityResponse401Type1:
    """ 
        Attributes:
            data (BuildMaterializedEntityResponse401Type1DataType1 | Error | Unset):
            error (BuildMaterializedEntityResponse401Type1Error | Unset):
     """

    data: BuildMaterializedEntityResponse401Type1DataType1 | Error | Unset = UNSET
    error: BuildMaterializedEntityResponse401Type1Error | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        from ..models.build_materialized_entity_response_401_type_1_data_type_1 import BuildMaterializedEntityResponse401Type1DataType1 # noqa: PLC0415
        from ..models.build_materialized_entity_response_401_type_1_error import BuildMaterializedEntityResponse401Type1Error # noqa: PLC0415
        from ..models.error import Error # noqa: PLC0415
        data: dict[str, Any] | Unset
        if isinstance(self.data, Unset):
            data = UNSET
        elif isinstance(self.data, Error):
            data = self.data.to_dict()
        else:
            data = self.data.to_dict()


        error: dict[str, Any] | Unset = UNSET
        if not isinstance(self.error, Unset):
            error = self.error.to_dict()


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if data is not UNSET:
            field_dict["data"] = data
        if error is not UNSET:
            field_dict["error"] = error

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        from ..models.build_materialized_entity_response_401_type_1_data_type_1 import BuildMaterializedEntityResponse401Type1DataType1 # noqa: PLC0415
        from ..models.build_materialized_entity_response_401_type_1_error import BuildMaterializedEntityResponse401Type1Error # noqa: PLC0415
        from ..models.error import Error # noqa: PLC0415
        d = dict(src_dict)
        def _parse_data(data: object) -> BuildMaterializedEntityResponse401Type1DataType1 | Error | Unset:
            if isinstance(data, Unset):
                return data
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                data_type_0 = Error.from_dict(data)



                return data_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            data_type_1 = BuildMaterializedEntityResponse401Type1DataType1.from_dict(data)



            return data_type_1

        data = _parse_data(d.pop("data", UNSET))


        _error = d.pop("error", UNSET)
        error: BuildMaterializedEntityResponse401Type1Error | Unset
        if isinstance(_error,  Unset):
            error = UNSET
        else:
            error = BuildMaterializedEntityResponse401Type1Error.from_dict(_error)




        build_materialized_entity_response_401_type_1 = cls(
            data=data,
            error=error,
        )


        build_materialized_entity_response_401_type_1.additional_properties = d
        return build_materialized_entity_response_401_type_1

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
