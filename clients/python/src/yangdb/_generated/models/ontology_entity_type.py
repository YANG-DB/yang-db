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





T = TypeVar("T", bound="OntologyEntityType")



@_attrs_define
class OntologyEntityType:
    """ 
        Attributes:
            id_field (list[str] | Unset):
            e_type (str | Unset):
            name (str | Unset):
            mandatory (list[str] | Unset):
            properties (list[str] | Unset):
            metadata (list[str] | Unset):
            display (list[str] | Unset):
            parent_type (list[str] | Unset):
            ai_context (AiContext | Unset): F46: optional hints for AI callers. Empty fields are left out.
     """

    id_field: list[str] | Unset = UNSET
    e_type: str | Unset = UNSET
    name: str | Unset = UNSET
    mandatory: list[str] | Unset = UNSET
    properties: list[str] | Unset = UNSET
    metadata: list[str] | Unset = UNSET
    display: list[str] | Unset = UNSET
    parent_type: list[str] | Unset = UNSET
    ai_context: AiContext | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        from ..models.ai_context import AiContext # noqa: PLC0415
        id_field: list[str] | Unset = UNSET
        if not isinstance(self.id_field, Unset):
            id_field = self.id_field



        e_type = self.e_type

        name = self.name

        mandatory: list[str] | Unset = UNSET
        if not isinstance(self.mandatory, Unset):
            mandatory = self.mandatory



        properties: list[str] | Unset = UNSET
        if not isinstance(self.properties, Unset):
            properties = self.properties



        metadata: list[str] | Unset = UNSET
        if not isinstance(self.metadata, Unset):
            metadata = self.metadata



        display: list[str] | Unset = UNSET
        if not isinstance(self.display, Unset):
            display = self.display



        parent_type: list[str] | Unset = UNSET
        if not isinstance(self.parent_type, Unset):
            parent_type = self.parent_type



        ai_context: dict[str, Any] | Unset = UNSET
        if not isinstance(self.ai_context, Unset):
            ai_context = self.ai_context.to_dict()


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if id_field is not UNSET:
            field_dict["idField"] = id_field
        if e_type is not UNSET:
            field_dict["eType"] = e_type
        if name is not UNSET:
            field_dict["name"] = name
        if mandatory is not UNSET:
            field_dict["mandatory"] = mandatory
        if properties is not UNSET:
            field_dict["properties"] = properties
        if metadata is not UNSET:
            field_dict["metadata"] = metadata
        if display is not UNSET:
            field_dict["display"] = display
        if parent_type is not UNSET:
            field_dict["parentType"] = parent_type
        if ai_context is not UNSET:
            field_dict["aiContext"] = ai_context

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        from ..models.ai_context import AiContext # noqa: PLC0415
        d = dict(src_dict)
        id_field = cast(list[str], d.pop("idField", UNSET))


        e_type = d.pop("eType", UNSET)

        name = d.pop("name", UNSET)

        mandatory = cast(list[str], d.pop("mandatory", UNSET))


        properties = cast(list[str], d.pop("properties", UNSET))


        metadata = cast(list[str], d.pop("metadata", UNSET))


        display = cast(list[str], d.pop("display", UNSET))


        parent_type = cast(list[str], d.pop("parentType", UNSET))


        _ai_context = d.pop("aiContext", UNSET)
        ai_context: AiContext | Unset
        if isinstance(_ai_context,  Unset):
            ai_context = UNSET
        else:
            ai_context = AiContext.from_dict(_ai_context)




        ontology_entity_type = cls(
            id_field=id_field,
            e_type=e_type,
            name=name,
            mandatory=mandatory,
            properties=properties,
            metadata=metadata,
            display=display,
            parent_type=parent_type,
            ai_context=ai_context,
        )


        ontology_entity_type.additional_properties = d
        return ontology_entity_type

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
