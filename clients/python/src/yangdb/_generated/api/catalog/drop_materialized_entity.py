from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.drop_materialized_entity_response_401_type_1 import DropMaterializedEntityResponse401Type1
from ...models.drop_materialized_entity_response_403_type_1 import DropMaterializedEntityResponse403Type1
from ...models.drop_materialized_entity_response_404_type_1 import DropMaterializedEntityResponse404Type1
from ...models.drop_materialized_entity_response_409_type_1 import DropMaterializedEntityResponse409Type1
from ...models.drop_materialized_entity_response_500_type_1 import DropMaterializedEntityResponse500Type1
from ...models.error import Error
from ...models.materialized_status_response import MaterializedStatusResponse
from ...types import UNSET, Unset
from typing import cast



def _get_kwargs(
    id: str,
    entity: str,
    *,
    force: bool | Unset = False,

) -> dict[str, Any]:
    

    

    params: dict[str, Any] = {}

    params["force"] = force


    params = {k: v for k, v in params.items() if v is not UNSET and v is not None}


    _kwargs: dict[str, Any] = {
        "method": "delete",
        "url": "/catalog/indexProvider/{id}/materialized/{entity}".format(id=quote(str(id), safe=""),entity=quote(str(entity), safe=""),),
        "params": params,
    }


    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> DropMaterializedEntityResponse401Type1 | Error | DropMaterializedEntityResponse403Type1 | Error | DropMaterializedEntityResponse404Type1 | Error | DropMaterializedEntityResponse409Type1 | Error | DropMaterializedEntityResponse500Type1 | Error | MaterializedStatusResponse | None:
    if response.status_code == 200:
        response_200 = MaterializedStatusResponse.from_dict(response.json())



        return response_200

    if response.status_code == 401:
        def _parse_response_401(data: object) -> DropMaterializedEntityResponse401Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = DropMaterializedEntityResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 403:
        def _parse_response_403(data: object) -> DropMaterializedEntityResponse403Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_403_type_0 = Error.from_dict(data)



                return response_403_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_403_type_1 = DropMaterializedEntityResponse403Type1.from_dict(data)



            return response_403_type_1

        response_403 = _parse_response_403(response.json())

        return response_403

    if response.status_code == 404:
        def _parse_response_404(data: object) -> DropMaterializedEntityResponse404Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_404_type_0 = Error.from_dict(data)



                return response_404_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_404_type_1 = DropMaterializedEntityResponse404Type1.from_dict(data)



            return response_404_type_1

        response_404 = _parse_response_404(response.json())

        return response_404

    if response.status_code == 409:
        def _parse_response_409(data: object) -> DropMaterializedEntityResponse409Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_409_type_0 = Error.from_dict(data)



                return response_409_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_409_type_1 = DropMaterializedEntityResponse409Type1.from_dict(data)



            return response_409_type_1

        response_409 = _parse_response_409(response.json())

        return response_409

    if response.status_code == 500:
        def _parse_response_500(data: object) -> DropMaterializedEntityResponse500Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = DropMaterializedEntityResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[DropMaterializedEntityResponse401Type1 | Error | DropMaterializedEntityResponse403Type1 | Error | DropMaterializedEntityResponse404Type1 | Error | DropMaterializedEntityResponse409Type1 | Error | DropMaterializedEntityResponse500Type1 | Error | MaterializedStatusResponse]:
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
    force: bool | Unset = False,

) -> Response[DropMaterializedEntityResponse401Type1 | Error | DropMaterializedEntityResponse403Type1 | Error | DropMaterializedEntityResponse404Type1 | Error | DropMaterializedEntityResponse409Type1 | Error | DropMaterializedEntityResponse500Type1 | Error | MaterializedStatusResponse]:
    """ Drop a materialized entity's index

     Deletes the transform, the index and the pipeline. An index the engine did not build for this entity
    is left alone (409). Needs `fuse.materialized.enabled = true` in the engine's configuration, else
    403.

    Args:
        id (str):
        entity (str):
        force (bool | Unset):  Default: False.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[DropMaterializedEntityResponse401Type1 | Error | DropMaterializedEntityResponse403Type1 | Error | DropMaterializedEntityResponse404Type1 | Error | DropMaterializedEntityResponse409Type1 | Error | DropMaterializedEntityResponse500Type1 | Error | MaterializedStatusResponse]
     """


    kwargs = _get_kwargs(
        id=id,
entity=entity,
force=force,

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
    force: bool | Unset = False,

) -> DropMaterializedEntityResponse401Type1 | Error | DropMaterializedEntityResponse403Type1 | Error | DropMaterializedEntityResponse404Type1 | Error | DropMaterializedEntityResponse409Type1 | Error | DropMaterializedEntityResponse500Type1 | Error | MaterializedStatusResponse | None:
    """ Drop a materialized entity's index

     Deletes the transform, the index and the pipeline. An index the engine did not build for this entity
    is left alone (409). Needs `fuse.materialized.enabled = true` in the engine's configuration, else
    403.

    Args:
        id (str):
        entity (str):
        force (bool | Unset):  Default: False.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        DropMaterializedEntityResponse401Type1 | Error | DropMaterializedEntityResponse403Type1 | Error | DropMaterializedEntityResponse404Type1 | Error | DropMaterializedEntityResponse409Type1 | Error | DropMaterializedEntityResponse500Type1 | Error | MaterializedStatusResponse
     """


    return sync_detailed(
        id=id,
entity=entity,
client=client,
force=force,

    ).parsed

async def asyncio_detailed(
    id: str,
    entity: str,
    *,
    client: AuthenticatedClient | Client,
    force: bool | Unset = False,

) -> Response[DropMaterializedEntityResponse401Type1 | Error | DropMaterializedEntityResponse403Type1 | Error | DropMaterializedEntityResponse404Type1 | Error | DropMaterializedEntityResponse409Type1 | Error | DropMaterializedEntityResponse500Type1 | Error | MaterializedStatusResponse]:
    """ Drop a materialized entity's index

     Deletes the transform, the index and the pipeline. An index the engine did not build for this entity
    is left alone (409). Needs `fuse.materialized.enabled = true` in the engine's configuration, else
    403.

    Args:
        id (str):
        entity (str):
        force (bool | Unset):  Default: False.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[DropMaterializedEntityResponse401Type1 | Error | DropMaterializedEntityResponse403Type1 | Error | DropMaterializedEntityResponse404Type1 | Error | DropMaterializedEntityResponse409Type1 | Error | DropMaterializedEntityResponse500Type1 | Error | MaterializedStatusResponse]
     """


    kwargs = _get_kwargs(
        id=id,
entity=entity,
force=force,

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
    force: bool | Unset = False,

) -> DropMaterializedEntityResponse401Type1 | Error | DropMaterializedEntityResponse403Type1 | Error | DropMaterializedEntityResponse404Type1 | Error | DropMaterializedEntityResponse409Type1 | Error | DropMaterializedEntityResponse500Type1 | Error | MaterializedStatusResponse | None:
    """ Drop a materialized entity's index

     Deletes the transform, the index and the pipeline. An index the engine did not build for this entity
    is left alone (409). Needs `fuse.materialized.enabled = true` in the engine's configuration, else
    403.

    Args:
        id (str):
        entity (str):
        force (bool | Unset):  Default: False.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        DropMaterializedEntityResponse401Type1 | Error | DropMaterializedEntityResponse403Type1 | Error | DropMaterializedEntityResponse404Type1 | Error | DropMaterializedEntityResponse409Type1 | Error | DropMaterializedEntityResponse500Type1 | Error | MaterializedStatusResponse
     """


    return (await asyncio_detailed(
        id=id,
entity=entity,
client=client,
force=force,

    )).parsed
