from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset
from typing import cast

if TYPE_CHECKING:
  from ..models.v1_extension_element import V1ExtensionElement
  from ..models.v1_optional_comp import V1OptionalComp
  from ..models.v1_quant_1 import V1Quant1
  from ..models.v1_rel import V1Rel
  from ..models.v1_rel_pattern import V1RelPattern
  from ..models.v1_rel_prop_group import V1RelPropGroup
  from ..models.v1_rel_untyped import V1RelUntyped
  from ..models.v1_start import V1Start
  from ..models.v1e_concrete import V1EConcrete
  from ..models.v1e_prop_group import V1EPropGroup
  from ..models.v1e_typed import V1ETyped
  from ..models.v1e_untyped import V1EUntyped
  from ..models.yang_dbv1_query_projected_fields_item import YangDBV1QueryProjectedFieldsItem





T = TypeVar("T", bound="YangDBV1Query")



@_attrs_define
class YangDBV1Query:
    """ A V1 query: the body of POST /query/v1 (JSON Schema also served at `GET /query/v1/schema`, docs/spec/v1 in the
    repository). Wire format of a V1 query, the body of POST /fuse/query/v1. A query is a flat list of elements;
    elements refer to each other by eNum through 'next' and 'b'. The core element types are specified in full and reject
    unknown fields (the engine silently ignores them). Element and constraint types outside the core are accepted as
    'extension' types with an open shape. Rules a JSON Schema cannot express (references point at existing eNums, eNums
    are unique, no cycles, entities and relations alternate, names exist in the ontology) are in docs/spec/v1/README.md.

        Attributes:
            ont (str): Name of the ontology the query runs against.
            elements (list[Any | V1EConcrete | V1EPropGroup | V1ETyped | V1EUntyped | V1ExtensionElement | V1OptionalComp |
                V1Quant1 | V1Rel | V1RelPattern | V1RelPropGroup | V1RelUntyped | V1Start]): All elements of the query. Exactly
                one is a Start.
            name (str | Unset): Free-text query name.
            nonidentical (list[list[str]] | Unset): Extension: groups of eTags whose entities must be pairwise distinct.
            projected_fields (list[YangDBV1QueryProjectedFieldsItem] | Unset): Extension: elements to project. When empty,
                every tagged element is projected.
     """

    ont: str
    elements: list[Any | V1EConcrete | V1EPropGroup | V1ETyped | V1EUntyped | V1ExtensionElement | V1OptionalComp | V1Quant1 | V1Rel | V1RelPattern | V1RelPropGroup | V1RelUntyped | V1Start]
    name: str | Unset = UNSET
    nonidentical: list[list[str]] | Unset = UNSET
    projected_fields: list[YangDBV1QueryProjectedFieldsItem] | Unset = UNSET





    def to_dict(self) -> dict[str, Any]:
        from ..models.v1_extension_element import V1ExtensionElement # noqa: PLC0415
        from ..models.v1_optional_comp import V1OptionalComp # noqa: PLC0415
        from ..models.v1_quant_1 import V1Quant1 # noqa: PLC0415
        from ..models.v1_rel import V1Rel # noqa: PLC0415
        from ..models.v1_rel_pattern import V1RelPattern # noqa: PLC0415
        from ..models.v1_rel_prop_group import V1RelPropGroup # noqa: PLC0415
        from ..models.v1_rel_untyped import V1RelUntyped # noqa: PLC0415
        from ..models.v1_start import V1Start # noqa: PLC0415
        from ..models.v1e_concrete import V1EConcrete # noqa: PLC0415
        from ..models.v1e_prop_group import V1EPropGroup # noqa: PLC0415
        from ..models.v1e_typed import V1ETyped # noqa: PLC0415
        from ..models.v1e_untyped import V1EUntyped # noqa: PLC0415
        from ..models.yang_dbv1_query_projected_fields_item import YangDBV1QueryProjectedFieldsItem # noqa: PLC0415
        ont = self.ont

        elements = []
        for elements_item_data in self.elements:
            elements_item: Any | dict[str, Any]
            if isinstance(elements_item_data, V1Start):
                elements_item = elements_item_data.to_dict()
            elif isinstance(elements_item_data, V1ETyped):
                elements_item = elements_item_data.to_dict()
            elif isinstance(elements_item_data, V1EConcrete):
                elements_item = elements_item_data.to_dict()
            elif isinstance(elements_item_data, V1EUntyped):
                elements_item = elements_item_data.to_dict()
            elif isinstance(elements_item_data, V1Rel):
                elements_item = elements_item_data.to_dict()
            elif isinstance(elements_item_data, V1RelPattern):
                elements_item = elements_item_data.to_dict()
            elif isinstance(elements_item_data, V1RelUntyped):
                elements_item = elements_item_data.to_dict()
            elif isinstance(elements_item_data, V1Quant1):
                elements_item = elements_item_data.to_dict()
            elif isinstance(elements_item_data, V1EPropGroup):
                elements_item = elements_item_data.to_dict()
            elif isinstance(elements_item_data, V1RelPropGroup):
                elements_item = elements_item_data.to_dict()
            elif isinstance(elements_item_data, V1OptionalComp):
                elements_item = elements_item_data.to_dict()
            elif isinstance(elements_item_data, V1ExtensionElement):
                elements_item = elements_item_data.to_dict()
            else:
                elements_item = elements_item_data
            elements.append(elements_item)



        name = self.name

        nonidentical: list[list[str]] | Unset = UNSET
        if not isinstance(self.nonidentical, Unset):
            nonidentical = []
            for nonidentical_item_data in self.nonidentical:
                nonidentical_item = nonidentical_item_data


                nonidentical.append(nonidentical_item)



        projected_fields: list[dict[str, Any]] | Unset = UNSET
        if not isinstance(self.projected_fields, Unset):
            projected_fields = []
            for projected_fields_item_data in self.projected_fields:
                projected_fields_item = projected_fields_item_data.to_dict()
                projected_fields.append(projected_fields_item)




        field_dict: dict[str, Any] = {}

        field_dict.update({
            "ont": ont,
            "elements": elements,
        })
        if name is not UNSET:
            field_dict["name"] = name
        if nonidentical is not UNSET:
            field_dict["nonidentical"] = nonidentical
        if projected_fields is not UNSET:
            field_dict["projectedFields"] = projected_fields

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        from ..models.v1_extension_element import V1ExtensionElement # noqa: PLC0415
        from ..models.v1_optional_comp import V1OptionalComp # noqa: PLC0415
        from ..models.v1_quant_1 import V1Quant1 # noqa: PLC0415
        from ..models.v1_rel import V1Rel # noqa: PLC0415
        from ..models.v1_rel_pattern import V1RelPattern # noqa: PLC0415
        from ..models.v1_rel_prop_group import V1RelPropGroup # noqa: PLC0415
        from ..models.v1_rel_untyped import V1RelUntyped # noqa: PLC0415
        from ..models.v1_start import V1Start # noqa: PLC0415
        from ..models.v1e_concrete import V1EConcrete # noqa: PLC0415
        from ..models.v1e_prop_group import V1EPropGroup # noqa: PLC0415
        from ..models.v1e_typed import V1ETyped # noqa: PLC0415
        from ..models.v1e_untyped import V1EUntyped # noqa: PLC0415
        from ..models.yang_dbv1_query_projected_fields_item import YangDBV1QueryProjectedFieldsItem # noqa: PLC0415
        d = dict(src_dict)
        ont = d.pop("ont")

        elements = []
        _elements = d.pop("elements")
        for elements_item_data in (_elements):
            def _parse_elements_item(data: object) -> Any | V1EConcrete | V1EPropGroup | V1ETyped | V1EUntyped | V1ExtensionElement | V1OptionalComp | V1Quant1 | V1Rel | V1RelPattern | V1RelPropGroup | V1RelUntyped | V1Start:
                try:
                    if not isinstance(data, dict):
                        raise TypeError()
                    componentsschemas_v1_element_type_0 = V1Start.from_dict(data)



                    return componentsschemas_v1_element_type_0
                except (TypeError, ValueError, AttributeError, KeyError):
                    pass
                try:
                    if not isinstance(data, dict):
                        raise TypeError()
                    componentsschemas_v1_element_type_1 = V1ETyped.from_dict(data)



                    return componentsschemas_v1_element_type_1
                except (TypeError, ValueError, AttributeError, KeyError):
                    pass
                try:
                    if not isinstance(data, dict):
                        raise TypeError()
                    componentsschemas_v1_element_type_2 = V1EConcrete.from_dict(data)



                    return componentsschemas_v1_element_type_2
                except (TypeError, ValueError, AttributeError, KeyError):
                    pass
                try:
                    if not isinstance(data, dict):
                        raise TypeError()
                    componentsschemas_v1_element_type_3 = V1EUntyped.from_dict(data)



                    return componentsschemas_v1_element_type_3
                except (TypeError, ValueError, AttributeError, KeyError):
                    pass
                try:
                    if not isinstance(data, dict):
                        raise TypeError()
                    componentsschemas_v1_element_type_4 = V1Rel.from_dict(data)



                    return componentsschemas_v1_element_type_4
                except (TypeError, ValueError, AttributeError, KeyError):
                    pass
                try:
                    if not isinstance(data, dict):
                        raise TypeError()
                    componentsschemas_v1_element_type_5 = V1RelPattern.from_dict(data)



                    return componentsschemas_v1_element_type_5
                except (TypeError, ValueError, AttributeError, KeyError):
                    pass
                try:
                    if not isinstance(data, dict):
                        raise TypeError()
                    componentsschemas_v1_element_type_6 = V1RelUntyped.from_dict(data)



                    return componentsschemas_v1_element_type_6
                except (TypeError, ValueError, AttributeError, KeyError):
                    pass
                try:
                    if not isinstance(data, dict):
                        raise TypeError()
                    componentsschemas_v1_element_type_7 = V1Quant1.from_dict(data)



                    return componentsschemas_v1_element_type_7
                except (TypeError, ValueError, AttributeError, KeyError):
                    pass
                try:
                    if not isinstance(data, dict):
                        raise TypeError()
                    componentsschemas_v1_element_type_9 = V1EPropGroup.from_dict(data)



                    return componentsschemas_v1_element_type_9
                except (TypeError, ValueError, AttributeError, KeyError):
                    pass
                try:
                    if not isinstance(data, dict):
                        raise TypeError()
                    componentsschemas_v1_element_type_11 = V1RelPropGroup.from_dict(data)



                    return componentsschemas_v1_element_type_11
                except (TypeError, ValueError, AttributeError, KeyError):
                    pass
                try:
                    if not isinstance(data, dict):
                        raise TypeError()
                    componentsschemas_v1_element_type_12 = V1OptionalComp.from_dict(data)



                    return componentsschemas_v1_element_type_12
                except (TypeError, ValueError, AttributeError, KeyError):
                    pass
                try:
                    if not isinstance(data, dict):
                        raise TypeError()
                    componentsschemas_v1_element_type_13 = V1ExtensionElement.from_dict(data)



                    return componentsschemas_v1_element_type_13
                except (TypeError, ValueError, AttributeError, KeyError):
                    pass
                return cast(Any | V1EConcrete | V1EPropGroup | V1ETyped | V1EUntyped | V1ExtensionElement | V1OptionalComp | V1Quant1 | V1Rel | V1RelPattern | V1RelPropGroup | V1RelUntyped | V1Start, data)

            elements_item = _parse_elements_item(elements_item_data)

            elements.append(elements_item)


        name = d.pop("name", UNSET)

        _nonidentical = d.pop("nonidentical", UNSET)
        nonidentical: list[list[str]] | Unset = UNSET
        if _nonidentical is not UNSET:
            nonidentical = []
            for nonidentical_item_data in _nonidentical:
                nonidentical_item = cast(list[str], nonidentical_item_data)

                nonidentical.append(nonidentical_item)


        _projected_fields = d.pop("projectedFields", UNSET)
        projected_fields: list[YangDBV1QueryProjectedFieldsItem] | Unset = UNSET
        if _projected_fields is not UNSET:
            projected_fields = []
            for projected_fields_item_data in _projected_fields:
                projected_fields_item = YangDBV1QueryProjectedFieldsItem.from_dict(projected_fields_item_data)



                projected_fields.append(projected_fields_item)


        yang_dbv1_query = cls(
            ont=ont,
            elements=elements,
            name=name,
            nonidentical=nonidentical,
            projected_fields=projected_fields,
        )

        return yang_dbv1_query

