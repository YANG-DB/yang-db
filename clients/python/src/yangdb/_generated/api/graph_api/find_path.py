from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.error import Error
from ...models.find_path_response_401_type_1 import FindPathResponse401Type1
from ...models.find_path_response_500_type_1 import FindPathResponse500Type1
from ...models.query_info import QueryInfo
from ...types import UNSET, Unset
from typing import cast



def _get_kwargs(
    *,
    ontology: str,
    source_entity: str,
    source_id: str | Unset = UNSET,
    target_entity: str | Unset = UNSET,
    target_id: str | Unset = UNSET,
    relation_type: str,
    max_hops: int,

) -> dict[str, Any]:
    

    

    params: dict[str, Any] = {}

    params["ontology"] = ontology

    params["sourceEntity"] = source_entity

    params["sourceId"] = source_id

    params["targetEntity"] = target_entity

    params["targetId"] = target_id

    params["relationType"] = relation_type

    params["maxHops"] = max_hops


    params = {k: v for k, v in params.items() if v is not UNSET and v is not None}


    _kwargs: dict[str, Any] = {
        "method": "get",
        "url": "/query/graph/api/findPath",
        "params": params,
    }


    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Error | FindPathResponse401Type1 | Error | FindPathResponse500Type1 | QueryInfo | None:
    if response.status_code == 200:
        response_200 = QueryInfo.from_dict(response.json())



        return response_200

    if response.status_code == 401:
        def _parse_response_401(data: object) -> Error | FindPathResponse401Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = FindPathResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 500:
        def _parse_response_500(data: object) -> Error | FindPathResponse500Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = FindPathResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[Error | FindPathResponse401Type1 | Error | FindPathResponse500Type1 | QueryInfo]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    *,
    client: AuthenticatedClient | Client,
    ontology: str,
    source_entity: str,
    source_id: str | Unset = UNSET,
    target_entity: str | Unset = UNSET,
    target_id: str | Unset = UNSET,
    relation_type: str,
    max_hops: int,

) -> Response[Error | FindPathResponse401Type1 | Error | FindPathResponse500Type1 | QueryInfo]:
    """ Execute find Path graph query

     Execute find Path graph query between two concrete vertices

    Args:
        ontology (str):
        source_entity (str):
        source_id (str | Unset):
        target_entity (str | Unset):
        target_id (str | Unset):
        relation_type (str):
        max_hops (int):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Error | FindPathResponse401Type1 | Error | FindPathResponse500Type1 | QueryInfo]
     """


    kwargs = _get_kwargs(
        ontology=ontology,
source_entity=source_entity,
source_id=source_id,
target_entity=target_entity,
target_id=target_id,
relation_type=relation_type,
max_hops=max_hops,

    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)

def sync(
    *,
    client: AuthenticatedClient | Client,
    ontology: str,
    source_entity: str,
    source_id: str | Unset = UNSET,
    target_entity: str | Unset = UNSET,
    target_id: str | Unset = UNSET,
    relation_type: str,
    max_hops: int,

) -> Error | FindPathResponse401Type1 | Error | FindPathResponse500Type1 | QueryInfo | None:
    """ Execute find Path graph query

     Execute find Path graph query between two concrete vertices

    Args:
        ontology (str):
        source_entity (str):
        source_id (str | Unset):
        target_entity (str | Unset):
        target_id (str | Unset):
        relation_type (str):
        max_hops (int):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Error | FindPathResponse401Type1 | Error | FindPathResponse500Type1 | QueryInfo
     """


    return sync_detailed(
        client=client,
ontology=ontology,
source_entity=source_entity,
source_id=source_id,
target_entity=target_entity,
target_id=target_id,
relation_type=relation_type,
max_hops=max_hops,

    ).parsed

async def asyncio_detailed(
    *,
    client: AuthenticatedClient | Client,
    ontology: str,
    source_entity: str,
    source_id: str | Unset = UNSET,
    target_entity: str | Unset = UNSET,
    target_id: str | Unset = UNSET,
    relation_type: str,
    max_hops: int,

) -> Response[Error | FindPathResponse401Type1 | Error | FindPathResponse500Type1 | QueryInfo]:
    """ Execute find Path graph query

     Execute find Path graph query between two concrete vertices

    Args:
        ontology (str):
        source_entity (str):
        source_id (str | Unset):
        target_entity (str | Unset):
        target_id (str | Unset):
        relation_type (str):
        max_hops (int):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Error | FindPathResponse401Type1 | Error | FindPathResponse500Type1 | QueryInfo]
     """


    kwargs = _get_kwargs(
        ontology=ontology,
source_entity=source_entity,
source_id=source_id,
target_entity=target_entity,
target_id=target_id,
relation_type=relation_type,
max_hops=max_hops,

    )

    response = await client.get_async_httpx_client().request(
        **kwargs
    )

    return _build_response(client=client, response=response)

async def asyncio(
    *,
    client: AuthenticatedClient | Client,
    ontology: str,
    source_entity: str,
    source_id: str | Unset = UNSET,
    target_entity: str | Unset = UNSET,
    target_id: str | Unset = UNSET,
    relation_type: str,
    max_hops: int,

) -> Error | FindPathResponse401Type1 | Error | FindPathResponse500Type1 | QueryInfo | None:
    """ Execute find Path graph query

     Execute find Path graph query between two concrete vertices

    Args:
        ontology (str):
        source_entity (str):
        source_id (str | Unset):
        target_entity (str | Unset):
        target_id (str | Unset):
        relation_type (str):
        max_hops (int):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Error | FindPathResponse401Type1 | Error | FindPathResponse500Type1 | QueryInfo
     """


    return (await asyncio_detailed(
        client=client,
ontology=ontology,
source_entity=source_entity,
source_id=source_id,
target_entity=target_entity,
target_id=target_id,
relation_type=relation_type,
max_hops=max_hops,

    )).parsed
