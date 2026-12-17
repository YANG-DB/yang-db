from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.v1_core_constraint_types import V1CoreConstraintTypes
from ..models.v1_extension_constraint_types import V1ExtensionConstraintTypes
from typing import cast






T = TypeVar("T", bound="V1AnyConstraint")



@_attrs_define
class V1AnyConstraint:
    """ 
        Attributes:
            type_ (V1CoreConstraintTypes | V1ExtensionConstraintTypes):
     """

    type_: V1CoreConstraintTypes | V1ExtensionConstraintTypes
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        type_: str
        if isinstance(self.type_, V1CoreConstraintTypes):
            type_ = self.type_.value
        else:
            type_ = self.type_.value



        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
            "type": type_,
        })

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        def _parse_type_(data: object) -> V1CoreConstraintTypes | V1ExtensionConstraintTypes:
            try:
                if not isinstance(data, str):
                    raise TypeError()
                type_type_0 = V1CoreConstraintTypes(data)



                return type_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, str):
                raise TypeError()
            type_type_1 = V1ExtensionConstraintTypes(data)



            return type_type_1

        type_ = _parse_type_(d.pop("type"))


        v1_any_constraint = cls(
            type_=type_,
        )


        v1_any_constraint.additional_properties = d
        return v1_any_constraint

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
