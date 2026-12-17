from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset
from typing import cast

if TYPE_CHECKING:
  from ..models.ontology_composite_type import OntologyCompositeType
  from ..models.ontology_directive import OntologyDirective
  from ..models.ontology_entity_type import OntologyEntityType
  from ..models.ontology_enumerated_type import OntologyEnumeratedType
  from ..models.ontology_property import OntologyProperty
  from ..models.ontology_relationship_type import OntologyRelationshipType





T = TypeVar("T", bound="Ontology")



@_attrs_define
class Ontology:
    """ An ontology: the entity and relationship types and their properties. Empty and unset fields are left out.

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
            ont (str): the ontology's name
            directives (list[OntologyDirective] | Unset):
            entity_types (list[OntologyEntityType] | Unset):
            relationship_types (list[OntologyRelationshipType] | Unset):
            properties (list[OntologyProperty] | Unset):
            enumerated_types (list[OntologyEnumeratedType] | Unset):
            composite_types (list[OntologyCompositeType] | Unset):
     """

    ont: str
    directives: list[OntologyDirective] | Unset = UNSET
    entity_types: list[OntologyEntityType] | Unset = UNSET
    relationship_types: list[OntologyRelationshipType] | Unset = UNSET
    properties: list[OntologyProperty] | Unset = UNSET
    enumerated_types: list[OntologyEnumeratedType] | Unset = UNSET
    composite_types: list[OntologyCompositeType] | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        from ..models.ontology_composite_type import OntologyCompositeType # noqa: PLC0415
        from ..models.ontology_directive import OntologyDirective # noqa: PLC0415
        from ..models.ontology_entity_type import OntologyEntityType # noqa: PLC0415
        from ..models.ontology_enumerated_type import OntologyEnumeratedType # noqa: PLC0415
        from ..models.ontology_property import OntologyProperty # noqa: PLC0415
        from ..models.ontology_relationship_type import OntologyRelationshipType # noqa: PLC0415
        ont = self.ont

        directives: list[dict[str, Any]] | Unset = UNSET
        if not isinstance(self.directives, Unset):
            directives = []
            for directives_item_data in self.directives:
                directives_item = directives_item_data.to_dict()
                directives.append(directives_item)



        entity_types: list[dict[str, Any]] | Unset = UNSET
        if not isinstance(self.entity_types, Unset):
            entity_types = []
            for entity_types_item_data in self.entity_types:
                entity_types_item = entity_types_item_data.to_dict()
                entity_types.append(entity_types_item)



        relationship_types: list[dict[str, Any]] | Unset = UNSET
        if not isinstance(self.relationship_types, Unset):
            relationship_types = []
            for relationship_types_item_data in self.relationship_types:
                relationship_types_item = relationship_types_item_data.to_dict()
                relationship_types.append(relationship_types_item)



        properties: list[dict[str, Any]] | Unset = UNSET
        if not isinstance(self.properties, Unset):
            properties = []
            for properties_item_data in self.properties:
                properties_item = properties_item_data.to_dict()
                properties.append(properties_item)



        enumerated_types: list[dict[str, Any]] | Unset = UNSET
        if not isinstance(self.enumerated_types, Unset):
            enumerated_types = []
            for enumerated_types_item_data in self.enumerated_types:
                enumerated_types_item = enumerated_types_item_data.to_dict()
                enumerated_types.append(enumerated_types_item)



        composite_types: list[dict[str, Any]] | Unset = UNSET
        if not isinstance(self.composite_types, Unset):
            composite_types = []
            for composite_types_item_data in self.composite_types:
                composite_types_item = composite_types_item_data.to_dict()
                composite_types.append(composite_types_item)




        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
            "ont": ont,
        })
        if directives is not UNSET:
            field_dict["directives"] = directives
        if entity_types is not UNSET:
            field_dict["entityTypes"] = entity_types
        if relationship_types is not UNSET:
            field_dict["relationshipTypes"] = relationship_types
        if properties is not UNSET:
            field_dict["properties"] = properties
        if enumerated_types is not UNSET:
            field_dict["enumeratedTypes"] = enumerated_types
        if composite_types is not UNSET:
            field_dict["compositeTypes"] = composite_types

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        from ..models.ontology_composite_type import OntologyCompositeType # noqa: PLC0415
        from ..models.ontology_directive import OntologyDirective # noqa: PLC0415
        from ..models.ontology_entity_type import OntologyEntityType # noqa: PLC0415
        from ..models.ontology_enumerated_type import OntologyEnumeratedType # noqa: PLC0415
        from ..models.ontology_property import OntologyProperty # noqa: PLC0415
        from ..models.ontology_relationship_type import OntologyRelationshipType # noqa: PLC0415
        d = dict(src_dict)
        ont = d.pop("ont")

        _directives = d.pop("directives", UNSET)
        directives: list[OntologyDirective] | Unset = UNSET
        if _directives is not UNSET:
            directives = []
            for directives_item_data in _directives:
                directives_item = OntologyDirective.from_dict(directives_item_data)



                directives.append(directives_item)


        _entity_types = d.pop("entityTypes", UNSET)
        entity_types: list[OntologyEntityType] | Unset = UNSET
        if _entity_types is not UNSET:
            entity_types = []
            for entity_types_item_data in _entity_types:
                entity_types_item = OntologyEntityType.from_dict(entity_types_item_data)



                entity_types.append(entity_types_item)


        _relationship_types = d.pop("relationshipTypes", UNSET)
        relationship_types: list[OntologyRelationshipType] | Unset = UNSET
        if _relationship_types is not UNSET:
            relationship_types = []
            for relationship_types_item_data in _relationship_types:
                relationship_types_item = OntologyRelationshipType.from_dict(relationship_types_item_data)



                relationship_types.append(relationship_types_item)


        _properties = d.pop("properties", UNSET)
        properties: list[OntologyProperty] | Unset = UNSET
        if _properties is not UNSET:
            properties = []
            for properties_item_data in _properties:
                properties_item = OntologyProperty.from_dict(properties_item_data)



                properties.append(properties_item)


        _enumerated_types = d.pop("enumeratedTypes", UNSET)
        enumerated_types: list[OntologyEnumeratedType] | Unset = UNSET
        if _enumerated_types is not UNSET:
            enumerated_types = []
            for enumerated_types_item_data in _enumerated_types:
                enumerated_types_item = OntologyEnumeratedType.from_dict(enumerated_types_item_data)



                enumerated_types.append(enumerated_types_item)


        _composite_types = d.pop("compositeTypes", UNSET)
        composite_types: list[OntologyCompositeType] | Unset = UNSET
        if _composite_types is not UNSET:
            composite_types = []
            for composite_types_item_data in _composite_types:
                composite_types_item = OntologyCompositeType.from_dict(composite_types_item_data)



                composite_types.append(composite_types_item)


        ontology = cls(
            ont=ont,
            directives=directives,
            entity_types=entity_types,
            relationship_types=relationship_types,
            properties=properties,
            enumerated_types=enumerated_types,
            composite_types=composite_types,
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
