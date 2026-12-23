from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.error import Error
from ...models.get_projection_progress_response_401_type_1 import GetProjectionProgressResponse401Type1
from ...models.get_projection_progress_response_404_type_1 import GetProjectionProgressResponse404Type1
from ...models.get_projection_progress_response_500_type_1 import GetProjectionProgressResponse500Type1
from typing import cast



def _get_kwargs(
    query_id: str,

) -> dict[str, Any]:
    

    

    

    _kwargs: dict[str, Any] = {
        "method": "get",
        "url": "/query/{query_id}/projection/progress".format(query_id=quote(str(query_id), safe=""),),
    }


    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Any | Error | GetProjectionProgressResponse401Type1 | Error | GetProjectionProgressResponse404Type1 | Error | GetProjectionProgressResponse500Type1 | None:
    if response.status_code == 200:
        response_200 = cast(Any, None)
        return response_200

    if response.status_code == 401:
        def _parse_response_401(data: object) -> Error | GetProjectionProgressResponse401Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = GetProjectionProgressResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 404:
        def _parse_response_404(data: object) -> Error | GetProjectionProgressResponse404Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_404_type_0 = Error.from_dict(data)



                return response_404_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_404_type_1 = GetProjectionProgressResponse404Type1.from_dict(data)



            return response_404_type_1

        response_404 = _parse_response_404(response.json())

        return response_404

    if response.status_code == 500:
        def _parse_response_500(data: object) -> Error | GetProjectionProgressResponse500Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = GetProjectionProgressResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[Any | Error | GetProjectionProgressResponse401Type1 | Error | GetProjectionProgressResponse404Type1 | Error | GetProjectionProgressResponse500Type1]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    query_id: str,
    *,
    client: AuthenticatedClient | Client,

) -> Response[Any | Error | GetProjectionProgressResponse401Type1 | Error | GetProjectionProgressResponse404Type1 | Error | GetProjectionProgressResponse500Type1]:
    """ How far saving a query's results has got

     Progress of the query's `cursorType=projection` save: `state` (`running`, `done` or `failed`),
    `rows` and `pages` (bulk batches) saved so far, `errors` (documents the bulk writes refused; a bulk
    that failed as a whole counts as one), where the time went (`readNanos` waiting for searches,
    `engineNanos` in the engine, `writeNanos` waiting for the bulk writes), `startedAt`, `finishedAt`
    and `error` (why it failed; with `errors`, also why documents were refused, up to 10 different
    causes, and then it is set on a `done` projection too). `truncated` (`budget`, `limit`, `hop`) is
    set when a budget with `onBreach: truncate` or an engine cap cut a `done` projection short. Kept in
    this engine's memory, so a restart forgets it. Create the cursor with `"async": true` to save on a
    background thread and poll this call.

    Args:
        query_id (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Any | Error | GetProjectionProgressResponse401Type1 | Error | GetProjectionProgressResponse404Type1 | Error | GetProjectionProgressResponse500Type1]
     """


    kwargs = _get_kwargs(
        query_id=query_id,

    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)

def sync(
    query_id: str,
    *,
    client: AuthenticatedClient | Client,

) -> Any | Error | GetProjectionProgressResponse401Type1 | Error | GetProjectionProgressResponse404Type1 | Error | GetProjectionProgressResponse500Type1 | None:
    """ How far saving a query's results has got

     Progress of the query's `cursorType=projection` save: `state` (`running`, `done` or `failed`),
    `rows` and `pages` (bulk batches) saved so far, `errors` (documents the bulk writes refused; a bulk
    that failed as a whole counts as one), where the time went (`readNanos` waiting for searches,
    `engineNanos` in the engine, `writeNanos` waiting for the bulk writes), `startedAt`, `finishedAt`
    and `error` (why it failed; with `errors`, also why documents were refused, up to 10 different
    causes, and then it is set on a `done` projection too). `truncated` (`budget`, `limit`, `hop`) is
    set when a budget with `onBreach: truncate` or an engine cap cut a `done` projection short. Kept in
    this engine's memory, so a restart forgets it. Create the cursor with `"async": true` to save on a
    background thread and poll this call.

    Args:
        query_id (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Any | Error | GetProjectionProgressResponse401Type1 | Error | GetProjectionProgressResponse404Type1 | Error | GetProjectionProgressResponse500Type1
     """


    return sync_detailed(
        query_id=query_id,
client=client,

    ).parsed

async def asyncio_detailed(
    query_id: str,
    *,
    client: AuthenticatedClient | Client,

) -> Response[Any | Error | GetProjectionProgressResponse401Type1 | Error | GetProjectionProgressResponse404Type1 | Error | GetProjectionProgressResponse500Type1]:
    """ How far saving a query's results has got

     Progress of the query's `cursorType=projection` save: `state` (`running`, `done` or `failed`),
    `rows` and `pages` (bulk batches) saved so far, `errors` (documents the bulk writes refused; a bulk
    that failed as a whole counts as one), where the time went (`readNanos` waiting for searches,
    `engineNanos` in the engine, `writeNanos` waiting for the bulk writes), `startedAt`, `finishedAt`
    and `error` (why it failed; with `errors`, also why documents were refused, up to 10 different
    causes, and then it is set on a `done` projection too). `truncated` (`budget`, `limit`, `hop`) is
    set when a budget with `onBreach: truncate` or an engine cap cut a `done` projection short. Kept in
    this engine's memory, so a restart forgets it. Create the cursor with `"async": true` to save on a
    background thread and poll this call.

    Args:
        query_id (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Any | Error | GetProjectionProgressResponse401Type1 | Error | GetProjectionProgressResponse404Type1 | Error | GetProjectionProgressResponse500Type1]
     """


    kwargs = _get_kwargs(
        query_id=query_id,

    )

    response = await client.get_async_httpx_client().request(
        **kwargs
    )

    return _build_response(client=client, response=response)

async def asyncio(
    query_id: str,
    *,
    client: AuthenticatedClient | Client,

) -> Any | Error | GetProjectionProgressResponse401Type1 | Error | GetProjectionProgressResponse404Type1 | Error | GetProjectionProgressResponse500Type1 | None:
    """ How far saving a query's results has got

     Progress of the query's `cursorType=projection` save: `state` (`running`, `done` or `failed`),
    `rows` and `pages` (bulk batches) saved so far, `errors` (documents the bulk writes refused; a bulk
    that failed as a whole counts as one), where the time went (`readNanos` waiting for searches,
    `engineNanos` in the engine, `writeNanos` waiting for the bulk writes), `startedAt`, `finishedAt`
    and `error` (why it failed; with `errors`, also why documents were refused, up to 10 different
    causes, and then it is set on a `done` projection too). `truncated` (`budget`, `limit`, `hop`) is
    set when a budget with `onBreach: truncate` or an engine cap cut a `done` projection short. Kept in
    this engine's memory, so a restart forgets it. Create the cursor with `"async": true` to save on a
    background thread and poll this call.

    Args:
        query_id (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Any | Error | GetProjectionProgressResponse401Type1 | Error | GetProjectionProgressResponse404Type1 | Error | GetProjectionProgressResponse500Type1
     """


    return (await asyncio_detailed(
        query_id=query_id,
client=client,

    )).parsed
