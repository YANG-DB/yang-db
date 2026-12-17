from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset






T = TypeVar("T", bound="OntologyEPair")



@_attrs_define
class OntologyEPair:
    """ 
        Attributes:
            name (str | Unset):
            e_type_a (str | Unset):
            side_a_id_field (str | Unset):
            e_type_b (str | Unset):
            side_b_id_field (str | Unset):
     """

    name: str | Unset = UNSET
    e_type_a: str | Unset = UNSET
    side_a_id_field: str | Unset = UNSET
    e_type_b: str | Unset = UNSET
    side_b_id_field: str | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        name = self.name

        e_type_a = self.e_type_a

        side_a_id_field = self.side_a_id_field

        e_type_b = self.e_type_b

        side_b_id_field = self.side_b_id_field


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if name is not UNSET:
            field_dict["name"] = name
        if e_type_a is not UNSET:
            field_dict["eTypeA"] = e_type_a
        if side_a_id_field is not UNSET:
            field_dict["sideAIdField"] = side_a_id_field
        if e_type_b is not UNSET:
            field_dict["eTypeB"] = e_type_b
        if side_b_id_field is not UNSET:
            field_dict["sideBIdField"] = side_b_id_field

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        name = d.pop("name", UNSET)

        e_type_a = d.pop("eTypeA", UNSET)

        side_a_id_field = d.pop("sideAIdField", UNSET)

        e_type_b = d.pop("eTypeB", UNSET)

        side_b_id_field = d.pop("sideBIdField", UNSET)

        ontology_e_pair = cls(
            name=name,
            e_type_a=e_type_a,
            side_a_id_field=side_a_id_field,
            e_type_b=e_type_b,
            side_b_id_field=side_b_id_field,
        )


        ontology_e_pair.additional_properties = d
        return ontology_e_pair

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
