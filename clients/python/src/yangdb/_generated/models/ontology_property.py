from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.ontology_property_search_type_item import OntologyPropertySearchTypeItem
from ..types import UNSET, Unset
from typing import cast

if TYPE_CHECKING:
  from ..models.ai_context import AiContext





T = TypeVar("T", bound="OntologyProperty")



@_attrs_define
class OntologyProperty:
    """ 
        Attributes:
            p_type (str | Unset):
            name (str | Unset):
            type_ (str | Unset):
            search_type (list[OntologyPropertySearchTypeItem] | Unset):
            ai_context (AiContext | Unset): F46: optional hints for AI callers. Empty fields are left out.
     """

    p_type: str | Unset = UNSET
    name: str | Unset = UNSET
    type_: str | Unset = UNSET
    search_type: list[OntologyPropertySearchTypeItem] | Unset = UNSET
    ai_context: AiContext | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        from ..models.ai_context import AiContext # noqa: PLC0415
        p_type = self.p_type

        name = self.name

        type_ = self.type_

        search_type: list[str] | Unset = UNSET
        if not isinstance(self.search_type, Unset):
            search_type = []
            for search_type_item_data in self.search_type:
                search_type_item = search_type_item_data.value
                search_type.append(search_type_item)



        ai_context: dict[str, Any] | Unset = UNSET
        if not isinstance(self.ai_context, Unset):
            ai_context = self.ai_context.to_dict()


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if p_type is not UNSET:
            field_dict["pType"] = p_type
        if name is not UNSET:
            field_dict["name"] = name
        if type_ is not UNSET:
            field_dict["type"] = type_
        if search_type is not UNSET:
            field_dict["searchType"] = search_type
        if ai_context is not UNSET:
            field_dict["aiContext"] = ai_context

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        from ..models.ai_context import AiContext # noqa: PLC0415
        d = dict(src_dict)
        p_type = d.pop("pType", UNSET)

        name = d.pop("name", UNSET)

        type_ = d.pop("type", UNSET)

        _search_type = d.pop("searchType", UNSET)
        search_type: list[OntologyPropertySearchTypeItem] | Unset = UNSET
        if _search_type is not UNSET:
            search_type = []
            for search_type_item_data in _search_type:
                search_type_item = OntologyPropertySearchTypeItem(search_type_item_data)



                search_type.append(search_type_item)


        _ai_context = d.pop("aiContext", UNSET)
        ai_context: AiContext | Unset
        if isinstance(_ai_context,  Unset):
            ai_context = UNSET
        else:
            ai_context = AiContext.from_dict(_ai_context)




        ontology_property = cls(
            p_type=p_type,
            name=name,
            type_=type_,
            search_type=search_type,
            ai_context=ai_context,
        )


        ontology_property.additional_properties = d
        return ontology_property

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
