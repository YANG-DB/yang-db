from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.error import Error
from ...models.list_projections_response_400_type_1 import ListProjectionsResponse400Type1
from ...models.list_projections_response_401_type_1 import ListProjectionsResponse401Type1
from ...models.list_projections_response_500_type_1 import ListProjectionsResponse500Type1
from ...types import UNSET, Unset
from typing import cast



def _get_kwargs(
    *,
    size: int | Unset = UNSET,
    ontology: str | Unset = UNSET,

) -> dict[str, Any]:
    

    

    params: dict[str, Any] = {}

    params["size"] = size

    params["ontology"] = ontology


    params = {k: v for k, v in params.items() if v is not UNSET and v is not None}


    _kwargs: dict[str, Any] = {
        "method": "get",
        "url": "/projection",
        "params": params,
    }


    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Any | Error | ListProjectionsResponse400Type1 | Error | ListProjectionsResponse401Type1 | Error | ListProjectionsResponse500Type1 | None:
    if response.status_code == 200:
        response_200 = cast(Any, None)
        return response_200

    if response.status_code == 400:
        def _parse_response_400(data: object) -> Error | ListProjectionsResponse400Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_400_type_0 = Error.from_dict(data)



                return response_400_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_400_type_1 = ListProjectionsResponse400Type1.from_dict(data)



            return response_400_type_1

        response_400 = _parse_response_400(response.json())

        return response_400

    if response.status_code == 401:
        def _parse_response_401(data: object) -> Error | ListProjectionsResponse401Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = ListProjectionsResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 500:
        def _parse_response_500(data: object) -> Error | ListProjectionsResponse500Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = ListProjectionsResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[Any | Error | ListProjectionsResponse400Type1 | Error | ListProjectionsResponse401Type1 | Error | ListProjectionsResponse500Type1]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    *,
    client: AuthenticatedClient | Client,
    size: int | Unset = UNSET,
    ontology: str | Unset = UNSET,

) -> Response[Any | Error | ListProjectionsResponse400Type1 | Error | ListProjectionsResponse401Type1 | Error | ListProjectionsResponse500Type1]:
    """ List the queries with saved (projected) results

     One entry per query, newest first: `queryId`, `ontology`, `index` (`projection_<ontology>`, or
    `projection` for rows saved by 0.12 and before), `rows`, and `created` (the query's creation time,
    epoch milliseconds). `queries` and `rows` count everything saved, not only the entries listed.

    Args:
        size (int | Unset):
        ontology (str | Unset):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Any | Error | ListProjectionsResponse400Type1 | Error | ListProjectionsResponse401Type1 | Error | ListProjectionsResponse500Type1]
     """


    kwargs = _get_kwargs(
        size=size,
ontology=ontology,

    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)

def sync(
    *,
    client: AuthenticatedClient | Client,
    size: int | Unset = UNSET,
    ontology: str | Unset = UNSET,

) -> Any | Error | ListProjectionsResponse400Type1 | Error | ListProjectionsResponse401Type1 | Error | ListProjectionsResponse500Type1 | None:
    """ List the queries with saved (projected) results

     One entry per query, newest first: `queryId`, `ontology`, `index` (`projection_<ontology>`, or
    `projection` for rows saved by 0.12 and before), `rows`, and `created` (the query's creation time,
    epoch milliseconds). `queries` and `rows` count everything saved, not only the entries listed.

    Args:
        size (int | Unset):
        ontology (str | Unset):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Any | Error | ListProjectionsResponse400Type1 | Error | ListProjectionsResponse401Type1 | Error | ListProjectionsResponse500Type1
     """


    return sync_detailed(
        client=client,
size=size,
ontology=ontology,

    ).parsed

async def asyncio_detailed(
    *,
    client: AuthenticatedClient | Client,
    size: int | Unset = UNSET,
    ontology: str | Unset = UNSET,

) -> Response[Any | Error | ListProjectionsResponse400Type1 | Error | ListProjectionsResponse401Type1 | Error | ListProjectionsResponse500Type1]:
    """ List the queries with saved (projected) results

     One entry per query, newest first: `queryId`, `ontology`, `index` (`projection_<ontology>`, or
    `projection` for rows saved by 0.12 and before), `rows`, and `created` (the query's creation time,
    epoch milliseconds). `queries` and `rows` count everything saved, not only the entries listed.

    Args:
        size (int | Unset):
        ontology (str | Unset):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Any | Error | ListProjectionsResponse400Type1 | Error | ListProjectionsResponse401Type1 | Error | ListProjectionsResponse500Type1]
     """


    kwargs = _get_kwargs(
        size=size,
ontology=ontology,

    )

    response = await client.get_async_httpx_client().request(
        **kwargs
    )

    return _build_response(client=client, response=response)

async def asyncio(
    *,
    client: AuthenticatedClient | Client,
    size: int | Unset = UNSET,
    ontology: str | Unset = UNSET,

) -> Any | Error | ListProjectionsResponse400Type1 | Error | ListProjectionsResponse401Type1 | Error | ListProjectionsResponse500Type1 | None:
    """ List the queries with saved (projected) results

     One entry per query, newest first: `queryId`, `ontology`, `index` (`projection_<ontology>`, or
    `projection` for rows saved by 0.12 and before), `rows`, and `created` (the query's creation time,
    epoch milliseconds). `queries` and `rows` count everything saved, not only the entries listed.

    Args:
        size (int | Unset):
        ontology (str | Unset):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Any | Error | ListProjectionsResponse400Type1 | Error | ListProjectionsResponse401Type1 | Error | ListProjectionsResponse500Type1
     """


    return (await asyncio_detailed(
        client=client,
size=size,
ontology=ontology,

    )).parsed
