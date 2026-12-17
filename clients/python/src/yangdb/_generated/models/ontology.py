from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset






T = TypeVar("T", bound="Ontology")



@_attrs_define
class Ontology:
    """ 
        Example:
            {'ont': 'LesMiserables', 'entityTypes': [{'eType': 'Person', 'name': 'Person', 'metadata': [], 'properties':
                ['id', 'firstName', 'lastName', 'gender', 'birthDate', 'deathDate', 'name']}], 'relationshipTypes': [{'rType':
                'Know', 'name': 'Know', 'directional': True, 'ePairs': [{'eTypeA': 'Person', 'eTypeB': 'Person'}], 'metadata':
                [], 'properties': ['id', 'startDate']}], 'properties': [{'pType': 'id', 'name': 'id', 'type': 'string'},
                {'pType': 'firstName', 'name': 'firstName', 'type': 'string'}, {'pType': 'lastName', 'name': 'lastName', 'type':
                'string'}, {'pType': 'gender', 'name': 'gender', 'type': 'string'}, {'pType': 'birthDate', 'name': 'birthDate',
                'type': 'date'}, {'pType': 'startDate', 'name': 'startDate', 'type': 'date'}, {'pType': 'deathDate', 'name':
                'deathDate', 'type': 'string'}, {'pType': 'name', 'name': 'name', 'type': 'string'}]}

        Attributes:
            id (int | Unset):
            name (str | Unset):
            query (str | Unset):
     """

    id: int | Unset = UNSET
    name: str | Unset = UNSET
    query: str | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        id = self.id

        name = self.name

        query = self.query


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if id is not UNSET:
            field_dict["id"] = id
        if name is not UNSET:
            field_dict["name"] = name
        if query is not UNSET:
            field_dict["query"] = query

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        id = d.pop("id", UNSET)

        name = d.pop("name", UNSET)

        query = d.pop("query", UNSET)

        ontology = cls(
            id=id,
            name=name,
            query=query,
        )


        ontology.additional_properties = d
        return ontology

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
