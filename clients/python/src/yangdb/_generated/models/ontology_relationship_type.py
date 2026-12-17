from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset
from typing import cast

if TYPE_CHECKING:
  from ..models.ai_context import AiContext
  from ..models.ontology_e_pair import OntologyEPair





T = TypeVar("T", bound="OntologyRelationshipType")



@_attrs_define
class OntologyRelationshipType:
    """ 
        Attributes:
            id_field (list[str] | Unset):
            r_type (str | Unset):
            name (str | Unset):
            directional (bool | Unset):
            mandatory (list[str] | Unset):
            e_pairs (list[OntologyEPair] | Unset):
            properties (list[str] | Unset):
            metadata (list[str] | Unset):
            ai_context (AiContext | Unset): F46: optional hints for AI callers. Empty fields are left out.
            d_br_name (str | Unset):
     """

    id_field: list[str] | Unset = UNSET
    r_type: str | Unset = UNSET
    name: str | Unset = UNSET
    directional: bool | Unset = UNSET
    mandatory: list[str] | Unset = UNSET
    e_pairs: list[OntologyEPair] | Unset = UNSET
    properties: list[str] | Unset = UNSET
    metadata: list[str] | Unset = UNSET
    ai_context: AiContext | Unset = UNSET
    d_br_name: str | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        from ..models.ai_context import AiContext # noqa: PLC0415
        from ..models.ontology_e_pair import OntologyEPair # noqa: PLC0415
        id_field: list[str] | Unset = UNSET
        if not isinstance(self.id_field, Unset):
            id_field = self.id_field



        r_type = self.r_type

        name = self.name

        directional = self.directional

        mandatory: list[str] | Unset = UNSET
        if not isinstance(self.mandatory, Unset):
            mandatory = self.mandatory



        e_pairs: list[dict[str, Any]] | Unset = UNSET
        if not isinstance(self.e_pairs, Unset):
            e_pairs = []
            for e_pairs_item_data in self.e_pairs:
                e_pairs_item = e_pairs_item_data.to_dict()
                e_pairs.append(e_pairs_item)



        properties: list[str] | Unset = UNSET
        if not isinstance(self.properties, Unset):
            properties = self.properties



        metadata: list[str] | Unset = UNSET
        if not isinstance(self.metadata, Unset):
            metadata = self.metadata



        ai_context: dict[str, Any] | Unset = UNSET
        if not isinstance(self.ai_context, Unset):
            ai_context = self.ai_context.to_dict()

        d_br_name = self.d_br_name


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if id_field is not UNSET:
            field_dict["idField"] = id_field
        if r_type is not UNSET:
            field_dict["rType"] = r_type
        if name is not UNSET:
            field_dict["name"] = name
        if directional is not UNSET:
            field_dict["directional"] = directional
        if mandatory is not UNSET:
            field_dict["mandatory"] = mandatory
        if e_pairs is not UNSET:
            field_dict["ePairs"] = e_pairs
        if properties is not UNSET:
            field_dict["properties"] = properties
        if metadata is not UNSET:
            field_dict["metadata"] = metadata
        if ai_context is not UNSET:
            field_dict["aiContext"] = ai_context
        if d_br_name is not UNSET:
            field_dict["DBrName"] = d_br_name

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        from ..models.ai_context import AiContext # noqa: PLC0415
        from ..models.ontology_e_pair import OntologyEPair # noqa: PLC0415
        d = dict(src_dict)
        id_field = cast(list[str], d.pop("idField", UNSET))


        r_type = d.pop("rType", UNSET)

        name = d.pop("name", UNSET)

        directional = d.pop("directional", UNSET)

        mandatory = cast(list[str], d.pop("mandatory", UNSET))


        _e_pairs = d.pop("ePairs", UNSET)
        e_pairs: list[OntologyEPair] | Unset = UNSET
        if _e_pairs is not UNSET:
            e_pairs = []
            for e_pairs_item_data in _e_pairs:
                e_pairs_item = OntologyEPair.from_dict(e_pairs_item_data)



                e_pairs.append(e_pairs_item)


        properties = cast(list[str], d.pop("properties", UNSET))


        metadata = cast(list[str], d.pop("metadata", UNSET))


        _ai_context = d.pop("aiContext", UNSET)
        ai_context: AiContext | Unset
        if isinstance(_ai_context,  Unset):
            ai_context = UNSET
        else:
            ai_context = AiContext.from_dict(_ai_context)




        d_br_name = d.pop("DBrName", UNSET)

        ontology_relationship_type = cls(
            id_field=id_field,
            r_type=r_type,
            name=name,
            directional=directional,
            mandatory=mandatory,
            e_pairs=e_pairs,
            properties=properties,
            metadata=metadata,
            ai_context=ai_context,
            d_br_name=d_br_name,
        )


        ontology_relationship_type.additional_properties = d
        return ontology_relationship_type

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
