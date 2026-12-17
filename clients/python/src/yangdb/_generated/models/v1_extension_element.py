from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.v1_extension_element_types import V1ExtensionElementTypes






T = TypeVar("T", bound="V1ExtensionElement")



@_attrs_define
class V1ExtensionElement:
    """ An element type outside the core: accepted, not specified, so the shape is open. Accepted, not specified. HQuant is
    deprecated: use a RelPropGroup.

        Attributes:
            type_ (V1ExtensionElementTypes): Accepted, not specified. HQuant is deprecated: use a RelPropGroup.
            e_num (int): Element number, unique within the query.
     """

    type_: V1ExtensionElementTypes
    e_num: int
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        type_ = self.type_.value

        e_num = self.e_num


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
            "type": type_,
            "eNum": e_num,
        })

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        type_ = V1ExtensionElementTypes(d.pop("type"))




        e_num = d.pop("eNum")

        v1_extension_element = cls(
            type_=type_,
            e_num=e_num,
        )


        v1_extension_element.additional_properties = d
        return v1_extension_element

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
