from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset
from typing import cast






T = TypeVar("T", bound="AiContext")



@_attrs_define
class AiContext:
    """ F46: optional hints for AI callers. Empty fields are left out.

        Attributes:
            description (str | Unset):
            synonyms (list[str] | Unset):
            instructions (str | Unset):
            example_questions (list[str] | Unset):
     """

    description: str | Unset = UNSET
    synonyms: list[str] | Unset = UNSET
    instructions: str | Unset = UNSET
    example_questions: list[str] | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        description = self.description

        synonyms: list[str] | Unset = UNSET
        if not isinstance(self.synonyms, Unset):
            synonyms = self.synonyms



        instructions = self.instructions

        example_questions: list[str] | Unset = UNSET
        if not isinstance(self.example_questions, Unset):
            example_questions = self.example_questions




        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if description is not UNSET:
            field_dict["description"] = description
        if synonyms is not UNSET:
            field_dict["synonyms"] = synonyms
        if instructions is not UNSET:
            field_dict["instructions"] = instructions
        if example_questions is not UNSET:
            field_dict["exampleQuestions"] = example_questions

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        description = d.pop("description", UNSET)

        synonyms = cast(list[str], d.pop("synonyms", UNSET))


        instructions = d.pop("instructions", UNSET)

        example_questions = cast(list[str], d.pop("exampleQuestions", UNSET))


        ai_context = cls(
            description=description,
            synonyms=synonyms,
            instructions=instructions,
            example_questions=example_questions,
        )


        ai_context.additional_properties = d
        return ai_context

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
