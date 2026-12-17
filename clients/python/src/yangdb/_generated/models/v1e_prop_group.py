from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.v1_quant_type import V1QuantType
from ..types import UNSET, Unset
from typing import cast
from typing import Literal, cast






T = TypeVar("T", bound="V1EPropGroup")



@_attrs_define
class V1EPropGroup:
    """ Several entity properties combined by quantType (default 'all'), with nested groups. Props and groups live inside
    the group, not in the elements list.

        Attributes:
            type_ (Literal['EPropGroup']):
            e_num (int): Element number, unique within the query.
            quant_type (V1QuantType | Unset): How the branches of a quantifier combine: all = AND, some = OR.
            props (list[Any] | Unset):
            groups (list[V1EPropGroup] | Unset):
     """

    type_: Literal['EPropGroup']
    e_num: int
    quant_type: V1QuantType | Unset = UNSET
    props: list[Any] | Unset = UNSET
    groups: list[V1EPropGroup] | Unset = UNSET





    def to_dict(self) -> dict[str, Any]:
        type_ = self.type_

        e_num = self.e_num

        quant_type: str | Unset = UNSET
        if not isinstance(self.quant_type, Unset):
            quant_type = self.quant_type.value


        props: list[Any] | Unset = UNSET
        if not isinstance(self.props, Unset):
            props = []
            for props_item_data in self.props:
                props_item: Any
                props_item = props_item_data
                props.append(props_item)



        groups: list[dict[str, Any]] | Unset = UNSET
        if not isinstance(self.groups, Unset):
            groups = []
            for groups_item_data in self.groups:
                groups_item = groups_item_data.to_dict()
                groups.append(groups_item)




        field_dict: dict[str, Any] = {}

        field_dict.update({
            "type": type_,
            "eNum": e_num,
        })
        if quant_type is not UNSET:
            field_dict["quantType"] = quant_type
        if props is not UNSET:
            field_dict["props"] = props
        if groups is not UNSET:
            field_dict["groups"] = groups

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        type_ = cast(Literal['EPropGroup'] , d.pop("type"))
        if type_ != 'EPropGroup':
            raise ValueError(f"type must match const 'EPropGroup', got '{type_}'")

        e_num = d.pop("eNum")

        _quant_type = d.pop("quantType", UNSET)
        quant_type: V1QuantType | Unset
        if isinstance(_quant_type,  Unset):
            quant_type = UNSET
        else:
            quant_type = V1QuantType(_quant_type)




        _props = d.pop("props", UNSET)
        props: list[Any] | Unset = UNSET
        if _props is not UNSET:
            props = []
            for props_item_data in _props:
                def _parse_props_item(data: object) -> Any:
                    return cast(Any, data)

                props_item = _parse_props_item(props_item_data)

                props.append(props_item)


        _groups = d.pop("groups", UNSET)
        groups: list[V1EPropGroup] | Unset = UNSET
        if _groups is not UNSET:
            groups = []
            for groups_item_data in _groups:
                groups_item = V1EPropGroup.from_dict(groups_item_data)



                groups.append(groups_item)


        v1e_prop_group = cls(
            type_=type_,
            e_num=e_num,
            quant_type=quant_type,
            props=props,
            groups=groups,
        )

        return v1e_prop_group

