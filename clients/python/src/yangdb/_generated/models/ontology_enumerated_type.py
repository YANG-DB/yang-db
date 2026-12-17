from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset
from typing import cast

if TYPE_CHECKING:
  from ..models.ontology_value import OntologyValue





T = TypeVar("T", bound="OntologyEnumeratedType")



@_attrs_define
class OntologyEnumeratedType:
    """ 
        Attributes:
            e_type (str | Unset):
            values (list[OntologyValue] | Unset):
     """

    e_type: str | Unset = UNSET
    values: list[OntologyValue] | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        from ..models.ontology_value import OntologyValue # noqa: PLC0415
        e_type = self.e_type

        values: list[dict[str, Any]] | Unset = UNSET
        if not isinstance(self.values, Unset):
            values = []
            for values_item_data in self.values:
                values_item = values_item_data.to_dict()
                values.append(values_item)




        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if e_type is not UNSET:
            field_dict["eType"] = e_type
        if values is not UNSET:
            field_dict["values"] = values

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        from ..models.ontology_value import OntologyValue # noqa: PLC0415
        d = dict(src_dict)
        e_type = d.pop("eType", UNSET)

        _values = d.pop("values", UNSET)
        values: list[OntologyValue] | Unset = UNSET
        if _values is not UNSET:
            values = []
            for values_item_data in _values:
                values_item = OntologyValue.from_dict(values_item_data)



                values.append(values_item)


        ontology_enumerated_type = cls(
            e_type=e_type,
            values=values,
        )


        ontology_enumerated_type.additional_properties = d
        return ontology_enumerated_type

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
