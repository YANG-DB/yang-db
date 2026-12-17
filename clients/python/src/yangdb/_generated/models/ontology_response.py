from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..types import UNSET, Unset
from typing import cast

if TYPE_CHECKING:
  from ..models.content_response_error import ContentResponseError
  from ..models.content_response_external import ContentResponseExternal
  from ..models.ontology import Ontology
  from ..models.yangdb_query_profile import YANGDBQueryProfile





T = TypeVar("T", bound="OntologyResponse")



@_attrs_define
class OntologyResponse:
    """ A ContentResponse whose data is an Ontology.

        Attributes:
            elapsed (str): milliseconds the call took, zero-padded to at least 8 digits
            render_elapsed (str): milliseconds spent writing the body, zero-padded
            total_elapsed (str): elapsed plus renderElapsed, zero-padded
            request_id (str | Unset):
            external (ContentResponseExternal | Unset): the caller's external id and operation, when the request gave them
            data (Ontology | Unset): An ontology: the entity and relationship types and their properties. Empty and unset
                fields are left out. Example: {'ont': 'LesMiserables', 'entityTypes': [{'eType': 'Person', 'name': 'Person',
                'metadata': [], 'properties': ['id', 'firstName', 'lastName', 'gender', 'birthDate', 'deathDate', 'name']}],
                'relationshipTypes': [{'rType': 'Know', 'name': 'Know', 'directional': True, 'ePairs': [{'eTypeA': 'Person',
                'eTypeB': 'Person'}], 'metadata': [], 'properties': ['id', 'startDate']}], 'properties': [{'pType': 'id',
                'name': 'id', 'type': 'string'}, {'pType': 'firstName', 'name': 'firstName', 'type': 'string'}, {'pType':
                'lastName', 'name': 'lastName', 'type': 'string'}, {'pType': 'gender', 'name': 'gender', 'type': 'string'},
                {'pType': 'birthDate', 'name': 'birthDate', 'type': 'date'}, {'pType': 'startDate', 'name': 'startDate', 'type':
                'date'}, {'pType': 'deathDate', 'name': 'deathDate', 'type': 'string'}, {'pType': 'name', 'name': 'name',
                'type': 'string'}]}.
            error (ContentResponseError | Unset): on an engine failure only: the Java exception as written by Jackson
                (`message`, `stackTrace`, `cause`...). See the error responses for where each route puts its error.
            profile (YANGDBQueryProfile | Unset): The `profile` field of the response when `profile=true` (F3). Same schema
                as docs/spec/profile.schema.json.
     """

    elapsed: str
    render_elapsed: str
    total_elapsed: str
    request_id: str | Unset = UNSET
    external: ContentResponseExternal | Unset = UNSET
    data: Ontology | Unset = UNSET
    error: ContentResponseError | Unset = UNSET
    profile: YANGDBQueryProfile | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        from ..models.content_response_error import ContentResponseError # noqa: PLC0415
        from ..models.content_response_external import ContentResponseExternal # noqa: PLC0415
        from ..models.ontology import Ontology # noqa: PLC0415
        from ..models.yangdb_query_profile import YANGDBQueryProfile # noqa: PLC0415
        elapsed = self.elapsed

        render_elapsed = self.render_elapsed

        total_elapsed = self.total_elapsed

        request_id = self.request_id

        external: dict[str, Any] | Unset = UNSET
        if not isinstance(self.external, Unset):
            external = self.external.to_dict()

        data: dict[str, Any] | Unset = UNSET
        if not isinstance(self.data, Unset):
            data = self.data.to_dict()

        error: dict[str, Any] | Unset = UNSET
        if not isinstance(self.error, Unset):
            error = self.error.to_dict()

        profile: dict[str, Any] | Unset = UNSET
        if not isinstance(self.profile, Unset):
            profile = self.profile.to_dict()


        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
            "elapsed": elapsed,
            "renderElapsed": render_elapsed,
            "totalElapsed": total_elapsed,
        })
        if request_id is not UNSET:
            field_dict["requestId"] = request_id
        if external is not UNSET:
            field_dict["external"] = external
        if data is not UNSET:
            field_dict["data"] = data
        if error is not UNSET:
            field_dict["error"] = error
        if profile is not UNSET:
            field_dict["profile"] = profile

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        from ..models.content_response_error import ContentResponseError # noqa: PLC0415
        from ..models.content_response_external import ContentResponseExternal # noqa: PLC0415
        from ..models.ontology import Ontology # noqa: PLC0415
        from ..models.yangdb_query_profile import YANGDBQueryProfile # noqa: PLC0415
        d = dict(src_dict)
        elapsed = d.pop("elapsed")

        render_elapsed = d.pop("renderElapsed")

        total_elapsed = d.pop("totalElapsed")

        request_id = d.pop("requestId", UNSET)

        _external = d.pop("external", UNSET)
        external: ContentResponseExternal | Unset
        if isinstance(_external,  Unset):
            external = UNSET
        else:
            external = ContentResponseExternal.from_dict(_external)




        _data = d.pop("data", UNSET)
        data: Ontology | Unset
        if isinstance(_data,  Unset):
            data = UNSET
        else:
            data = Ontology.from_dict(_data)




        _error = d.pop("error", UNSET)
        error: ContentResponseError | Unset
        if isinstance(_error,  Unset):
            error = UNSET
        else:
            error = ContentResponseError.from_dict(_error)




        _profile = d.pop("profile", UNSET)
        profile: YANGDBQueryProfile | Unset
        if isinstance(_profile,  Unset):
            profile = UNSET
        else:
            profile = YANGDBQueryProfile.from_dict(_profile)




        ontology_response = cls(
            elapsed=elapsed,
            render_elapsed=render_elapsed,
            total_elapsed=total_elapsed,
            request_id=request_id,
            external=external,
            data=data,
            error=error,
            profile=profile,
        )


        ontology_response.additional_properties = d
        return ontology_response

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
