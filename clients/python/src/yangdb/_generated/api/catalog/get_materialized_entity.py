from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.error import Error
from ...models.get_materialized_entity_response_401_type_1 import GetMaterializedEntityResponse401Type1
from ...models.get_materialized_entity_response_403_type_1 import GetMaterializedEntityResponse403Type1
from ...models.get_materialized_entity_response_404_type_1 import GetMaterializedEntityResponse404Type1
from ...models.get_materialized_entity_response_409_type_1 import GetMaterializedEntityResponse409Type1
from ...models.get_materialized_entity_response_500_type_1 import GetMaterializedEntityResponse500Type1
from ...models.materialized_status_response import MaterializedStatusResponse
from typing import cast



def _get_kwargs(
    id: str,
    entity: str,

) -> dict[str, Any]:
    

    

    

    _kwargs: dict[str, Any] = {
        "method": "get",
        "url": "/catalog/indexProvider/{id}/materialized/{entity}".format(id=quote(str(id), safe=""),entity=quote(str(entity), safe=""),),
    }


    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Error | GetMaterializedEntityResponse401Type1 | Error | GetMaterializedEntityResponse403Type1 | Error | GetMaterializedEntityResponse404Type1 | Error | GetMaterializedEntityResponse409Type1 | Error | GetMaterializedEntityResponse500Type1 | MaterializedStatusResponse | None:
    if response.status_code == 200:
        response_200 = MaterializedStatusResponse.from_dict(response.json())



        return response_200

    if response.status_code == 401:
        def _parse_response_401(data: object) -> Error | GetMaterializedEntityResponse401Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = GetMaterializedEntityResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 403:
        def _parse_response_403(data: object) -> Error | GetMaterializedEntityResponse403Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_403_type_0 = Error.from_dict(data)



                return response_403_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_403_type_1 = GetMaterializedEntityResponse403Type1.from_dict(data)



            return response_403_type_1

        response_403 = _parse_response_403(response.json())

        return response_403

    if response.status_code == 404:
        def _parse_response_404(data: object) -> Error | GetMaterializedEntityResponse404Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_404_type_0 = Error.from_dict(data)



                return response_404_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_404_type_1 = GetMaterializedEntityResponse404Type1.from_dict(data)



            return response_404_type_1

        response_404 = _parse_response_404(response.json())

        return response_404

    if response.status_code == 409:
        def _parse_response_409(data: object) -> Error | GetMaterializedEntityResponse409Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_409_type_0 = Error.from_dict(data)



                return response_409_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_409_type_1 = GetMaterializedEntityResponse409Type1.from_dict(data)



            return response_409_type_1

        response_409 = _parse_response_409(response.json())

        return response_409

    if response.status_code == 500:
        def _parse_response_500(data: object) -> Error | GetMaterializedEntityResponse500Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = GetMaterializedEntityResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[Error | GetMaterializedEntityResponse401Type1 | Error | GetMaterializedEntityResponse403Type1 | Error | GetMaterializedEntityResponse404Type1 | Error | GetMaterializedEntityResponse409Type1 | Error | GetMaterializedEntityResponse500Type1 | MaterializedStatusResponse]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    id: str,
    entity: str,
    *,
    client: AuthenticatedClient | Client,

) -> Response[Error | GetMaterializedEntityResponse401Type1 | Error | GetMaterializedEntityResponse403Type1 | Error | GetMaterializedEntityResponse404Type1 | Error | GetMaterializedEntityResponse409Type1 | Error | GetMaterializedEntityResponse500Type1 | MaterializedStatusResponse]:
    """ The status of a materialized entity

     The last run of its transform. Needs `fuse.materialized.enabled = true` in the engine's
    configuration, else 403.

    Args:
        id (str):
        entity (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Error | GetMaterializedEntityResponse401Type1 | Error | GetMaterializedEntityResponse403Type1 | Error | GetMaterializedEntityResponse404Type1 | Error | GetMaterializedEntityResponse409Type1 | Error | GetMaterializedEntityResponse500Type1 | MaterializedStatusResponse]
     """


    kwargs = _get_kwargs(
        id=id,
entity=entity,

    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)

def sync(
    id: str,
    entity: str,
    *,
    client: AuthenticatedClient | Client,

) -> Error | GetMaterializedEntityResponse401Type1 | Error | GetMaterializedEntityResponse403Type1 | Error | GetMaterializedEntityResponse404Type1 | Error | GetMaterializedEntityResponse409Type1 | Error | GetMaterializedEntityResponse500Type1 | MaterializedStatusResponse | None:
    """ The status of a materialized entity

     The last run of its transform. Needs `fuse.materialized.enabled = true` in the engine's
    configuration, else 403.

    Args:
        id (str):
        entity (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Error | GetMaterializedEntityResponse401Type1 | Error | GetMaterializedEntityResponse403Type1 | Error | GetMaterializedEntityResponse404Type1 | Error | GetMaterializedEntityResponse409Type1 | Error | GetMaterializedEntityResponse500Type1 | MaterializedStatusResponse
     """


    return sync_detailed(
        id=id,
entity=entity,
client=client,

    ).parsed

async def asyncio_detailed(
    id: str,
    entity: str,
    *,
    client: AuthenticatedClient | Client,

) -> Response[Error | GetMaterializedEntityResponse401Type1 | Error | GetMaterializedEntityResponse403Type1 | Error | GetMaterializedEntityResponse404Type1 | Error | GetMaterializedEntityResponse409Type1 | Error | GetMaterializedEntityResponse500Type1 | MaterializedStatusResponse]:
    """ The status of a materialized entity

     The last run of its transform. Needs `fuse.materialized.enabled = true` in the engine's
    configuration, else 403.

    Args:
        id (str):
        entity (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Error | GetMaterializedEntityResponse401Type1 | Error | GetMaterializedEntityResponse403Type1 | Error | GetMaterializedEntityResponse404Type1 | Error | GetMaterializedEntityResponse409Type1 | Error | GetMaterializedEntityResponse500Type1 | MaterializedStatusResponse]
     """


    kwargs = _get_kwargs(
        id=id,
entity=entity,

    )

    response = await client.get_async_httpx_client().request(
        **kwargs
    )

    return _build_response(client=client, response=response)

async def asyncio(
    id: str,
    entity: str,
    *,
    client: AuthenticatedClient | Client,

) -> Error | GetMaterializedEntityResponse401Type1 | Error | GetMaterializedEntityResponse403Type1 | Error | GetMaterializedEntityResponse404Type1 | Error | GetMaterializedEntityResponse409Type1 | Error | GetMaterializedEntityResponse500Type1 | MaterializedStatusResponse | None:
    """ The status of a materialized entity

     The last run of its transform. Needs `fuse.materialized.enabled = true` in the engine's
    configuration, else 403.

    Args:
        id (str):
        entity (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Error | GetMaterializedEntityResponse401Type1 | Error | GetMaterializedEntityResponse403Type1 | Error | GetMaterializedEntityResponse404Type1 | Error | GetMaterializedEntityResponse409Type1 | Error | GetMaterializedEntityResponse500Type1 | MaterializedStatusResponse
     """


    return (await asyncio_detailed(
        id=id,
entity=entity,
client=client,

    )).parsed
