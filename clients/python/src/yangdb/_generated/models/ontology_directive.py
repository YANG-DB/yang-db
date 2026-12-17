from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.ontology_directive_type_type_1 import OntologyDirectiveTypeType1
from ..models.ontology_directive_type_type_2_type_1 import OntologyDirectiveTypeType2Type1
from ..models.ontology_directive_type_type_3_type_1 import OntologyDirectiveTypeType3Type1
from ..types import UNSET, Unset
from typing import cast






T = TypeVar("T", bound="OntologyDirective")



@_attrs_define
class OntologyDirective:
    """ 
        Attributes:
            type_ (None | OntologyDirectiveTypeType1 | OntologyDirectiveTypeType2Type1 | OntologyDirectiveTypeType3Type1 |
                Unset):
            domain (None | str | Unset):
            range_ (None | str | Unset):
            name (None | str | Unset):
     """

    type_: None | OntologyDirectiveTypeType1 | OntologyDirectiveTypeType2Type1 | OntologyDirectiveTypeType3Type1 | Unset = UNSET
    domain: None | str | Unset = UNSET
    range_: None | str | Unset = UNSET
    name: None | str | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        type_: None | str | Unset
        if isinstance(self.type_, Unset):
            type_ = UNSET
        elif isinstance(self.type_, OntologyDirectiveTypeType1):
            type_ = self.type_.value
        elif isinstance(self.type_, OntologyDirectiveTypeType2Type1):
            type_ = self.type_.value
        elif isinstance(self.type_, OntologyDirectiveTypeType3Type1):
            type_ = self.type_.value
        else:
            type_ = self.type_

        domain: None | str | Unset
        if isinstance(self.domain, Unset):
            domain = UNSET
        else:
            domain = self.domain

        range_: None | str | Unset
        if isinstance(self.range_, Unset):
            range_ = UNSET
        else:
            range_ = self.range_

        name: None | str | Unset
        if isinstance(self.name, Unset):
            name = UNSET
        else:
            name = self.name


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if type_ is not UNSET:
            field_dict["type"] = type_
        if domain is not UNSET:
            field_dict["domain"] = domain
        if range_ is not UNSET:
            field_dict["range"] = range_
        if name is not UNSET:
            field_dict["name"] = name

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        def _parse_type_(data: object) -> None | OntologyDirectiveTypeType1 | OntologyDirectiveTypeType2Type1 | OntologyDirectiveTypeType3Type1 | Unset:
            if data is None:
                return data
            if isinstance(data, Unset):
                return data
            try:
                if not isinstance(data, str):
                    raise TypeError()
                type_type_1 = OntologyDirectiveTypeType1(data)



                return type_type_1
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            try:
                if not isinstance(data, str):
                    raise TypeError()
                type_type_2_type_1 = OntologyDirectiveTypeType2Type1(data)



                return type_type_2_type_1
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            try:
                if not isinstance(data, str):
                    raise TypeError()
                type_type_3_type_1 = OntologyDirectiveTypeType3Type1(data)



                return type_type_3_type_1
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            return cast(None | OntologyDirectiveTypeType1 | OntologyDirectiveTypeType2Type1 | OntologyDirectiveTypeType3Type1 | Unset, data)

        type_ = _parse_type_(d.pop("type", UNSET))


        def _parse_domain(data: object) -> None | str | Unset:
            if data is None:
                return data
            if isinstance(data, Unset):
                return data
            return cast(None | str | Unset, data)

        domain = _parse_domain(d.pop("domain", UNSET))


        def _parse_range_(data: object) -> None | str | Unset:
            if data is None:
                return data
            if isinstance(data, Unset):
                return data
            return cast(None | str | Unset, data)

        range_ = _parse_range_(d.pop("range", UNSET))


        def _parse_name(data: object) -> None | str | Unset:
            if data is None:
                return data
            if isinstance(data, Unset):
                return data
            return cast(None | str | Unset, data)

        name = _parse_name(d.pop("name", UNSET))


        ontology_directive = cls(
            type_=type_,
            domain=domain,
            range_=range_,
            name=name,
        )


        ontology_directive.additional_properties = d
        return ontology_directive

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
