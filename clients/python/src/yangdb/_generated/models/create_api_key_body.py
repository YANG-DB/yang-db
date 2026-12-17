from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.create_api_key_body_role import CreateApiKeyBodyRole
from ..types import UNSET, Unset






T = TypeVar("T", bound="CreateApiKeyBody")



@_attrs_define
class CreateApiKeyBody:
    """ 
        Attributes:
            name (str):
            role (CreateApiKeyBodyRole | Unset):  Default: CreateApiKeyBodyRole.READ.
            expires (str | Unset): a date (the key works through that day, UTC) or an instant
     """

    name: str
    role: CreateApiKeyBodyRole | Unset = CreateApiKeyBodyRole.READ
    expires: str | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        name = self.name

        role: str | Unset = UNSET
        if not isinstance(self.role, Unset):
            role = self.role.value


        expires = self.expires


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
            "name": name,
        })
        if role is not UNSET:
            field_dict["role"] = role
        if expires is not UNSET:
            field_dict["expires"] = expires

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        name = d.pop("name")

        _role = d.pop("role", UNSET)
        role: CreateApiKeyBodyRole | Unset
        if isinstance(_role,  Unset):
            role = UNSET
        else:
            role = CreateApiKeyBodyRole(_role)




        expires = d.pop("expires", UNSET)

        create_api_key_body = cls(
            name=name,
            role=role,
            expires=expires,
        )


        create_api_key_body.additional_properties = d
        return create_api_key_body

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
