from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.csv_element_element_type_type_1 import CsvElementElementTypeType1
from ..models.csv_element_element_type_type_2_type_1 import CsvElementElementTypeType2Type1
from ..models.csv_element_element_type_type_3_type_1 import CsvElementElementTypeType3Type1
from ..types import UNSET, Unset
from typing import cast






T = TypeVar("T", bound="CsvElement")



@_attrs_define
class CsvElement:
    """ 
        Attributes:
            tag1 (None | str | Unset):
            tag2 (None | str | Unset):
            property_ (None | str | Unset):
            element_type (CsvElementElementTypeType1 | CsvElementElementTypeType2Type1 | CsvElementElementTypeType3Type1 |
                None | Unset):
     """

    tag1: None | str | Unset = UNSET
    tag2: None | str | Unset = UNSET
    property_: None | str | Unset = UNSET
    element_type: CsvElementElementTypeType1 | CsvElementElementTypeType2Type1 | CsvElementElementTypeType3Type1 | None | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        tag1: None | str | Unset
        if isinstance(self.tag1, Unset):
            tag1 = UNSET
        else:
            tag1 = self.tag1

        tag2: None | str | Unset
        if isinstance(self.tag2, Unset):
            tag2 = UNSET
        else:
            tag2 = self.tag2

        property_: None | str | Unset
        if isinstance(self.property_, Unset):
            property_ = UNSET
        else:
            property_ = self.property_

        element_type: None | str | Unset
        if isinstance(self.element_type, Unset):
            element_type = UNSET
        elif isinstance(self.element_type, CsvElementElementTypeType1):
            element_type = self.element_type.value
        elif isinstance(self.element_type, CsvElementElementTypeType2Type1):
            element_type = self.element_type.value
        elif isinstance(self.element_type, CsvElementElementTypeType3Type1):
            element_type = self.element_type.value
        else:
            element_type = self.element_type


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if tag1 is not UNSET:
            field_dict["tag1"] = tag1
        if tag2 is not UNSET:
            field_dict["tag2"] = tag2
        if property_ is not UNSET:
            field_dict["property"] = property_
        if element_type is not UNSET:
            field_dict["elementType"] = element_type

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        def _parse_tag1(data: object) -> None | str | Unset:
            if data is None:
                return data
            if isinstance(data, Unset):
                return data
            return cast(None | str | Unset, data)

        tag1 = _parse_tag1(d.pop("tag1", UNSET))


        def _parse_tag2(data: object) -> None | str | Unset:
            if data is None:
                return data
            if isinstance(data, Unset):
                return data
            return cast(None | str | Unset, data)

        tag2 = _parse_tag2(d.pop("tag2", UNSET))


        def _parse_property_(data: object) -> None | str | Unset:
            if data is None:
                return data
            if isinstance(data, Unset):
                return data
            return cast(None | str | Unset, data)

        property_ = _parse_property_(d.pop("property", UNSET))


        def _parse_element_type(data: object) -> CsvElementElementTypeType1 | CsvElementElementTypeType2Type1 | CsvElementElementTypeType3Type1 | None | Unset:
            if data is None:
                return data
            if isinstance(data, Unset):
                return data
            try:
                if not isinstance(data, str):
                    raise TypeError()
                element_type_type_1 = CsvElementElementTypeType1(data)



                return element_type_type_1
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            try:
                if not isinstance(data, str):
                    raise TypeError()
                element_type_type_2_type_1 = CsvElementElementTypeType2Type1(data)



                return element_type_type_2_type_1
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            try:
                if not isinstance(data, str):
                    raise TypeError()
                element_type_type_3_type_1 = CsvElementElementTypeType3Type1(data)



                return element_type_type_3_type_1
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            return cast(CsvElementElementTypeType1 | CsvElementElementTypeType2Type1 | CsvElementElementTypeType3Type1 | None | Unset, data)

        element_type = _parse_element_type(d.pop("elementType", UNSET))


        csv_element = cls(
            tag1=tag1,
            tag2=tag2,
            property_=property_,
            element_type=element_type,
        )


        csv_element.additional_properties = d
        return csv_element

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
