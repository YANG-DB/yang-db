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





T = TypeVar("T", bound="OntologyListResponse")



@_attrs_define
class OntologyListResponse:
    """ A ContentResponse whose data is the catalog's ontologies.

        Attributes:
            elapsed (str): milliseconds the call took, zero-padded to at least 8 digits
            render_elapsed (str): milliseconds spent writing the body, zero-padded
            total_elapsed (str): elapsed plus renderElapsed, zero-padded
            request_id (str | Unset):
            external (ContentResponseExternal | Unset): the caller's external id and operation, when the request gave them
            data (list[Ontology] | Unset): the answer; its type depends on the route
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
    data: list[Ontology] | Unset = UNSET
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

        data: list[dict[str, Any]] | Unset = UNSET
        if not isinstance(self.data, Unset):
            data = []
            for data_item_data in self.data:
                data_item = data_item_data.to_dict()
                data.append(data_item)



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
        data: list[Ontology] | Unset = UNSET
        if _data is not UNSET:
            data = []
            for data_item_data in _data:
                data_item = Ontology.from_dict(data_item_data)



                data.append(data_item)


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




        ontology_list_response = cls(
            elapsed=elapsed,
            render_elapsed=render_elapsed,
            total_elapsed=total_elapsed,
            request_id=request_id,
            external=external,
            data=data,
            error=error,
            profile=profile,
        )


        ontology_list_response.additional_properties = d
        return ontology_list_response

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
