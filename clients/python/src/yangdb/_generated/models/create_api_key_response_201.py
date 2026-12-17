from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.create_api_key_response_201_role import CreateApiKeyResponse201Role
from ..types import UNSET, Unset






T = TypeVar("T", bound="CreateApiKeyResponse201")



@_attrs_define
class CreateApiKeyResponse201:
    """ 
        Attributes:
            id (str | Unset):
            name (str | Unset):
            role (CreateApiKeyResponse201Role | Unset):
            created (int | Unset): epoch millis
            created_by (str | Unset):
            expires (int | Unset):
            revoked (int | Unset):
            last_used (int | Unset):
            active (bool | Unset):
            key (str | Unset): ydb_<id>_<secret>, shown once
     """

    id: str | Unset = UNSET
    name: str | Unset = UNSET
    role: CreateApiKeyResponse201Role | Unset = UNSET
    created: int | Unset = UNSET
    created_by: str | Unset = UNSET
    expires: int | Unset = UNSET
    revoked: int | Unset = UNSET
    last_used: int | Unset = UNSET
    active: bool | Unset = UNSET
    key: str | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        id = self.id

        name = self.name

        role: str | Unset = UNSET
        if not isinstance(self.role, Unset):
            role = self.role.value


        created = self.created

        created_by = self.created_by

        expires = self.expires

        revoked = self.revoked

        last_used = self.last_used

        active = self.active

        key = self.key


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if id is not UNSET:
            field_dict["id"] = id
        if name is not UNSET:
            field_dict["name"] = name
        if role is not UNSET:
            field_dict["role"] = role
        if created is not UNSET:
            field_dict["created"] = created
        if created_by is not UNSET:
            field_dict["createdBy"] = created_by
        if expires is not UNSET:
            field_dict["expires"] = expires
        if revoked is not UNSET:
            field_dict["revoked"] = revoked
        if last_used is not UNSET:
            field_dict["lastUsed"] = last_used
        if active is not UNSET:
            field_dict["active"] = active
        if key is not UNSET:
            field_dict["key"] = key

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        id = d.pop("id", UNSET)

        name = d.pop("name", UNSET)

        _role = d.pop("role", UNSET)
        role: CreateApiKeyResponse201Role | Unset
        if isinstance(_role,  Unset):
            role = UNSET
        else:
            role = CreateApiKeyResponse201Role(_role)




        created = d.pop("created", UNSET)

        created_by = d.pop("createdBy", UNSET)

        expires = d.pop("expires", UNSET)

        revoked = d.pop("revoked", UNSET)

        last_used = d.pop("lastUsed", UNSET)

        active = d.pop("active", UNSET)

        key = d.pop("key", UNSET)

        create_api_key_response_201 = cls(
            id=id,
            name=name,
            role=role,
            created=created,
            created_by=created_by,
            expires=expires,
            revoked=revoked,
            last_used=last_used,
            active=active,
            key=key,
        )


        create_api_key_response_201.additional_properties = d
        return create_api_key_response_201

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
