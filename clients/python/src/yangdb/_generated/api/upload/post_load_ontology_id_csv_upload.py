from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.error import Error
from ...models.post_load_ontology_id_csv_upload_body import PostLoadOntologyIdCsvUploadBody
from ...models.post_load_ontology_id_csv_upload_response_401_type_1 import PostLoadOntologyIdCsvUploadResponse401Type1
from ...models.post_load_ontology_id_csv_upload_response_403_type_1 import PostLoadOntologyIdCsvUploadResponse403Type1
from ...models.post_load_ontology_id_csv_upload_response_404_type_1 import PostLoadOntologyIdCsvUploadResponse404Type1
from ...models.post_load_ontology_id_csv_upload_response_500_type_1 import PostLoadOntologyIdCsvUploadResponse500Type1
from typing import cast



def _get_kwargs(
    id: str,
    *,
    body: PostLoadOntologyIdCsvUploadBody,
    directive: str,
    type_: str,
    label: str,

) -> dict[str, Any]:
    headers: dict[str, Any] = {}


    

    params: dict[str, Any] = {}

    params["directive"] = directive

    params["type"] = type_

    params["label"] = label


    params = {k: v for k, v in params.items() if v is not UNSET and v is not None}


    _kwargs: dict[str, Any] = {
        "method": "post",
        "url": "/load/ontology/{id}/csv/upload".format(id=quote(str(id), safe=""),),
        "params": params,
    }

    _kwargs["files"] = body.to_multipart()


    _kwargs["headers"] = headers
    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Any | Error | PostLoadOntologyIdCsvUploadResponse401Type1 | Error | PostLoadOntologyIdCsvUploadResponse403Type1 | Error | PostLoadOntologyIdCsvUploadResponse404Type1 | Error | PostLoadOntologyIdCsvUploadResponse500Type1 | None:
    if response.status_code == 200:
        response_200 = cast(Any, None)
        return response_200

    if response.status_code == 401:
        def _parse_response_401(data: object) -> Error | PostLoadOntologyIdCsvUploadResponse401Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = PostLoadOntologyIdCsvUploadResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 403:
        def _parse_response_403(data: object) -> Error | PostLoadOntologyIdCsvUploadResponse403Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_403_type_0 = Error.from_dict(data)



                return response_403_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_403_type_1 = PostLoadOntologyIdCsvUploadResponse403Type1.from_dict(data)



            return response_403_type_1

        response_403 = _parse_response_403(response.json())

        return response_403

    if response.status_code == 404:
        def _parse_response_404(data: object) -> Error | PostLoadOntologyIdCsvUploadResponse404Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_404_type_0 = Error.from_dict(data)



                return response_404_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_404_type_1 = PostLoadOntologyIdCsvUploadResponse404Type1.from_dict(data)



            return response_404_type_1

        response_404 = _parse_response_404(response.json())

        return response_404

    if response.status_code == 500:
        def _parse_response_500(data: object) -> Error | PostLoadOntologyIdCsvUploadResponse500Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = PostLoadOntologyIdCsvUploadResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[Any | Error | PostLoadOntologyIdCsvUploadResponse401Type1 | Error | PostLoadOntologyIdCsvUploadResponse403Type1 | Error | PostLoadOntologyIdCsvUploadResponse404Type1 | Error | PostLoadOntologyIdCsvUploadResponse500Type1]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    id: str,
    *,
    client: AuthenticatedClient | Client,
    body: PostLoadOntologyIdCsvUploadBody,
    directive: str,
    type_: str,
    label: str,

) -> Response[Any | Error | PostLoadOntologyIdCsvUploadResponse401Type1 | Error | PostLoadOntologyIdCsvUploadResponse403Type1 | Error | PostLoadOntologyIdCsvUploadResponse404Type1 | Error | PostLoadOntologyIdCsvUploadResponse500Type1]:
    """ Upload json/zip File with CSV file into DB according to specific ontology Transformer (see
    /catalog/ontology)

     Load CSV into DB according to specific ontology Transformer

    Args:
        id (str):
        directive (str):
        type_ (str):
        label (str):
        body (PostLoadOntologyIdCsvUploadBody):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Any | Error | PostLoadOntologyIdCsvUploadResponse401Type1 | Error | PostLoadOntologyIdCsvUploadResponse403Type1 | Error | PostLoadOntologyIdCsvUploadResponse404Type1 | Error | PostLoadOntologyIdCsvUploadResponse500Type1]
     """


    kwargs = _get_kwargs(
        id=id,
body=body,
directive=directive,
type_=type_,
label=label,

    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)

def sync(
    id: str,
    *,
    client: AuthenticatedClient | Client,
    body: PostLoadOntologyIdCsvUploadBody,
    directive: str,
    type_: str,
    label: str,

) -> Any | Error | PostLoadOntologyIdCsvUploadResponse401Type1 | Error | PostLoadOntologyIdCsvUploadResponse403Type1 | Error | PostLoadOntologyIdCsvUploadResponse404Type1 | Error | PostLoadOntologyIdCsvUploadResponse500Type1 | None:
    """ Upload json/zip File with CSV file into DB according to specific ontology Transformer (see
    /catalog/ontology)

     Load CSV into DB according to specific ontology Transformer

    Args:
        id (str):
        directive (str):
        type_ (str):
        label (str):
        body (PostLoadOntologyIdCsvUploadBody):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Any | Error | PostLoadOntologyIdCsvUploadResponse401Type1 | Error | PostLoadOntologyIdCsvUploadResponse403Type1 | Error | PostLoadOntologyIdCsvUploadResponse404Type1 | Error | PostLoadOntologyIdCsvUploadResponse500Type1
     """


    return sync_detailed(
        id=id,
client=client,
body=body,
directive=directive,
type_=type_,
label=label,

    ).parsed

async def asyncio_detailed(
    id: str,
    *,
    client: AuthenticatedClient | Client,
    body: PostLoadOntologyIdCsvUploadBody,
    directive: str,
    type_: str,
    label: str,

) -> Response[Any | Error | PostLoadOntologyIdCsvUploadResponse401Type1 | Error | PostLoadOntologyIdCsvUploadResponse403Type1 | Error | PostLoadOntologyIdCsvUploadResponse404Type1 | Error | PostLoadOntologyIdCsvUploadResponse500Type1]:
    """ Upload json/zip File with CSV file into DB according to specific ontology Transformer (see
    /catalog/ontology)

     Load CSV into DB according to specific ontology Transformer

    Args:
        id (str):
        directive (str):
        type_ (str):
        label (str):
        body (PostLoadOntologyIdCsvUploadBody):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Any | Error | PostLoadOntologyIdCsvUploadResponse401Type1 | Error | PostLoadOntologyIdCsvUploadResponse403Type1 | Error | PostLoadOntologyIdCsvUploadResponse404Type1 | Error | PostLoadOntologyIdCsvUploadResponse500Type1]
     """


    kwargs = _get_kwargs(
        id=id,
body=body,
directive=directive,
type_=type_,
label=label,

    )

    response = await client.get_async_httpx_client().request(
        **kwargs
    )

    return _build_response(client=client, response=response)

async def asyncio(
    id: str,
    *,
    client: AuthenticatedClient | Client,
    body: PostLoadOntologyIdCsvUploadBody,
    directive: str,
    type_: str,
    label: str,

) -> Any | Error | PostLoadOntologyIdCsvUploadResponse401Type1 | Error | PostLoadOntologyIdCsvUploadResponse403Type1 | Error | PostLoadOntologyIdCsvUploadResponse404Type1 | Error | PostLoadOntologyIdCsvUploadResponse500Type1 | None:
    """ Upload json/zip File with CSV file into DB according to specific ontology Transformer (see
    /catalog/ontology)

     Load CSV into DB according to specific ontology Transformer

    Args:
        id (str):
        directive (str):
        type_ (str):
        label (str):
        body (PostLoadOntologyIdCsvUploadBody):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Any | Error | PostLoadOntologyIdCsvUploadResponse401Type1 | Error | PostLoadOntologyIdCsvUploadResponse403Type1 | Error | PostLoadOntologyIdCsvUploadResponse404Type1 | Error | PostLoadOntologyIdCsvUploadResponse500Type1
     """


    return (await asyncio_detailed(
        id=id,
client=client,
body=body,
directive=directive,
type_=type_,
label=label,

    )).parsed
