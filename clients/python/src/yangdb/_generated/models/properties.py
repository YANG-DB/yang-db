from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset
from typing import cast

if TYPE_CHECKING:
  from ..models.property_ import Property





T = TypeVar("T", bound="Properties")



@_attrs_define
class Properties:
    """ 
        Attributes:
            any_of (Property | Unset):
     """

    any_of: Property | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        from ..models.property_ import Property # noqa: PLC0415
        any_of: dict[str, Any] | Unset = UNSET
        if not isinstance(self.any_of, Unset):
            any_of = self.any_of.to_dict()


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if any_of is not UNSET:
            field_dict["anyOf"] = any_of

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        from ..models.property_ import Property # noqa: PLC0415
        d = dict(src_dict)
        _any_of = d.pop("anyOf", UNSET)
        any_of: Property | Unset
        if isinstance(_any_of,  Unset):
            any_of = UNSET
        else:
            any_of = Property.from_dict(_any_of)




        properties = cls(
            any_of=any_of,
        )


        properties.additional_properties = d
        return properties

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
