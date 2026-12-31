from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.build_materialized_entity_response_400_type_1 import BuildMaterializedEntityResponse400Type1
from ...models.build_materialized_entity_response_401_type_1 import BuildMaterializedEntityResponse401Type1
from ...models.build_materialized_entity_response_403_type_1 import BuildMaterializedEntityResponse403Type1
from ...models.build_materialized_entity_response_404_type_1 import BuildMaterializedEntityResponse404Type1
from ...models.build_materialized_entity_response_409_type_1 import BuildMaterializedEntityResponse409Type1
from ...models.build_materialized_entity_response_500_type_1 import BuildMaterializedEntityResponse500Type1
from ...models.error import Error
from ...models.materialized_status_response import MaterializedStatusResponse
from typing import cast



def _get_kwargs(
    id: str,
    entity: str,

) -> dict[str, Any]:
    

    

    

    _kwargs: dict[str, Any] = {
        "method": "post",
        "url": "/catalog/indexProvider/{id}/materialized/{entity}".format(id=quote(str(id), safe=""),entity=quote(str(entity), safe=""),),
    }


    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> BuildMaterializedEntityResponse400Type1 | Error | BuildMaterializedEntityResponse401Type1 | Error | BuildMaterializedEntityResponse403Type1 | Error | BuildMaterializedEntityResponse404Type1 | Error | BuildMaterializedEntityResponse409Type1 | Error | BuildMaterializedEntityResponse500Type1 | Error | MaterializedStatusResponse | None:
    if response.status_code == 202:
        response_202 = MaterializedStatusResponse.from_dict(response.json())



        return response_202

    if response.status_code == 400:
        def _parse_response_400(data: object) -> BuildMaterializedEntityResponse400Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_400_type_0 = Error.from_dict(data)



                return response_400_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_400_type_1 = BuildMaterializedEntityResponse400Type1.from_dict(data)



            return response_400_type_1

        response_400 = _parse_response_400(response.json())

        return response_400

    if response.status_code == 401:
        def _parse_response_401(data: object) -> BuildMaterializedEntityResponse401Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = BuildMaterializedEntityResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 403:
        def _parse_response_403(data: object) -> BuildMaterializedEntityResponse403Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_403_type_0 = Error.from_dict(data)



                return response_403_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_403_type_1 = BuildMaterializedEntityResponse403Type1.from_dict(data)



            return response_403_type_1

        response_403 = _parse_response_403(response.json())

        return response_403

    if response.status_code == 404:
        def _parse_response_404(data: object) -> BuildMaterializedEntityResponse404Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_404_type_0 = Error.from_dict(data)



                return response_404_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_404_type_1 = BuildMaterializedEntityResponse404Type1.from_dict(data)



            return response_404_type_1

        response_404 = _parse_response_404(response.json())

        return response_404

    if response.status_code == 409:
        def _parse_response_409(data: object) -> BuildMaterializedEntityResponse409Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_409_type_0 = Error.from_dict(data)



                return response_409_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_409_type_1 = BuildMaterializedEntityResponse409Type1.from_dict(data)



            return response_409_type_1

        response_409 = _parse_response_409(response.json())

        return response_409

    if response.status_code == 500:
        def _parse_response_500(data: object) -> BuildMaterializedEntityResponse500Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = BuildMaterializedEntityResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[BuildMaterializedEntityResponse400Type1 | Error | BuildMaterializedEntityResponse401Type1 | Error | BuildMaterializedEntityResponse403Type1 | Error | BuildMaterializedEntityResponse404Type1 | Error | BuildMaterializedEntityResponse409Type1 | Error | BuildMaterializedEntityResponse500Type1 | Error | MaterializedStatusResponse]:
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

) -> Response[BuildMaterializedEntityResponse400Type1 | Error | BuildMaterializedEntityResponse401Type1 | Error | BuildMaterializedEntityResponse403Type1 | Error | BuildMaterializedEntityResponse404Type1 | Error | BuildMaterializedEntityResponse409Type1 | Error | BuildMaterializedEntityResponse500Type1 | Error | MaterializedStatusResponse]:
    """ Build a materialized entity's index

     Creates the index, an ingest pipeline and an OpenSearch transform, and starts one run. Refused (400)
    when the definition doesn't fit the source index, also when a text key contains the id's separator,
    and (409) when the index exists. Needs `fuse.materialized.enabled = true` in the engine's
    configuration, else 403.

    Args:
        id (str):
        entity (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[BuildMaterializedEntityResponse400Type1 | Error | BuildMaterializedEntityResponse401Type1 | Error | BuildMaterializedEntityResponse403Type1 | Error | BuildMaterializedEntityResponse404Type1 | Error | BuildMaterializedEntityResponse409Type1 | Error | BuildMaterializedEntityResponse500Type1 | Error | MaterializedStatusResponse]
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

) -> BuildMaterializedEntityResponse400Type1 | Error | BuildMaterializedEntityResponse401Type1 | Error | BuildMaterializedEntityResponse403Type1 | Error | BuildMaterializedEntityResponse404Type1 | Error | BuildMaterializedEntityResponse409Type1 | Error | BuildMaterializedEntityResponse500Type1 | Error | MaterializedStatusResponse | None:
    """ Build a materialized entity's index

     Creates the index, an ingest pipeline and an OpenSearch transform, and starts one run. Refused (400)
    when the definition doesn't fit the source index, also when a text key contains the id's separator,
    and (409) when the index exists. Needs `fuse.materialized.enabled = true` in the engine's
    configuration, else 403.

    Args:
        id (str):
        entity (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        BuildMaterializedEntityResponse400Type1 | Error | BuildMaterializedEntityResponse401Type1 | Error | BuildMaterializedEntityResponse403Type1 | Error | BuildMaterializedEntityResponse404Type1 | Error | BuildMaterializedEntityResponse409Type1 | Error | BuildMaterializedEntityResponse500Type1 | Error | MaterializedStatusResponse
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

) -> Response[BuildMaterializedEntityResponse400Type1 | Error | BuildMaterializedEntityResponse401Type1 | Error | BuildMaterializedEntityResponse403Type1 | Error | BuildMaterializedEntityResponse404Type1 | Error | BuildMaterializedEntityResponse409Type1 | Error | BuildMaterializedEntityResponse500Type1 | Error | MaterializedStatusResponse]:
    """ Build a materialized entity's index

     Creates the index, an ingest pipeline and an OpenSearch transform, and starts one run. Refused (400)
    when the definition doesn't fit the source index, also when a text key contains the id's separator,
    and (409) when the index exists. Needs `fuse.materialized.enabled = true` in the engine's
    configuration, else 403.

    Args:
        id (str):
        entity (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[BuildMaterializedEntityResponse400Type1 | Error | BuildMaterializedEntityResponse401Type1 | Error | BuildMaterializedEntityResponse403Type1 | Error | BuildMaterializedEntityResponse404Type1 | Error | BuildMaterializedEntityResponse409Type1 | Error | BuildMaterializedEntityResponse500Type1 | Error | MaterializedStatusResponse]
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

) -> BuildMaterializedEntityResponse400Type1 | Error | BuildMaterializedEntityResponse401Type1 | Error | BuildMaterializedEntityResponse403Type1 | Error | BuildMaterializedEntityResponse404Type1 | Error | BuildMaterializedEntityResponse409Type1 | Error | BuildMaterializedEntityResponse500Type1 | Error | MaterializedStatusResponse | None:
    """ Build a materialized entity's index

     Creates the index, an ingest pipeline and an OpenSearch transform, and starts one run. Refused (400)
    when the definition doesn't fit the source index, also when a text key contains the id's separator,
    and (409) when the index exists. Needs `fuse.materialized.enabled = true` in the engine's
    configuration, else 403.

    Args:
        id (str):
        entity (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        BuildMaterializedEntityResponse400Type1 | Error | BuildMaterializedEntityResponse401Type1 | Error | BuildMaterializedEntityResponse403Type1 | Error | BuildMaterializedEntityResponse404Type1 | Error | BuildMaterializedEntityResponse409Type1 | Error | BuildMaterializedEntityResponse500Type1 | Error | MaterializedStatusResponse
     """


    return (await asyncio_detailed(
        id=id,
entity=entity,
client=client,

    )).parsed
