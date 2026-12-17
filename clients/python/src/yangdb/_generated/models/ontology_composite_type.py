from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset
from typing import cast

if TYPE_CHECKING:
  from ..models.ontology_property import OntologyProperty





T = TypeVar("T", bound="OntologyCompositeType")



@_attrs_define
class OntologyCompositeType:
    """ 
        Attributes:
            c_type (None | str | Unset):
            properties (list[OntologyProperty] | None | Unset):
     """

    c_type: None | str | Unset = UNSET
    properties: list[OntologyProperty] | None | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        from ..models.ontology_property import OntologyProperty # noqa: PLC0415
        c_type: None | str | Unset
        if isinstance(self.c_type, Unset):
            c_type = UNSET
        else:
            c_type = self.c_type

        properties: list[dict[str, Any]] | None | Unset
        if isinstance(self.properties, Unset):
            properties = UNSET
        elif isinstance(self.properties, list):
            properties = []
            for properties_type_0_item_data in self.properties:
                properties_type_0_item = properties_type_0_item_data.to_dict()
                properties.append(properties_type_0_item)


        else:
            properties = self.properties


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if c_type is not UNSET:
            field_dict["cType"] = c_type
        if properties is not UNSET:
            field_dict["properties"] = properties

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        from ..models.ontology_property import OntologyProperty # noqa: PLC0415
        d = dict(src_dict)
        def _parse_c_type(data: object) -> None | str | Unset:
            if data is None:
                return data
            if isinstance(data, Unset):
                return data
            return cast(None | str | Unset, data)

        c_type = _parse_c_type(d.pop("cType", UNSET))


        def _parse_properties(data: object) -> list[OntologyProperty] | None | Unset:
            if data is None:
                return data
            if isinstance(data, Unset):
                return data
            try:
                if not isinstance(data, list):
                    raise TypeError()
                properties_type_0 = []
                _properties_type_0 = data
                for properties_type_0_item_data in (_properties_type_0):
                    properties_type_0_item = OntologyProperty.from_dict(properties_type_0_item_data)



                    properties_type_0.append(properties_type_0_item)

                return properties_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            return cast(list[OntologyProperty] | None | Unset, data)

        properties = _parse_properties(d.pop("properties", UNSET))


        ontology_composite_type = cls(
            c_type=c_type,
            properties=properties,
        )


        ontology_composite_type.additional_properties = d
        return ontology_composite_type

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
