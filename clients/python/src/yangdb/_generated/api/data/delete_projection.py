from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.delete_projection_response_401_type_1 import DeleteProjectionResponse401Type1
from ...models.delete_projection_response_403_type_1 import DeleteProjectionResponse403Type1
from ...models.delete_projection_response_500_type_1 import DeleteProjectionResponse500Type1
from ...models.error import Error
from typing import cast



def _get_kwargs(
    query_id: str,

) -> dict[str, Any]:
    

    

    

    _kwargs: dict[str, Any] = {
        "method": "delete",
        "url": "/query/{query_id}/projection".format(query_id=quote(str(query_id), safe=""),),
    }


    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Any | DeleteProjectionResponse401Type1 | Error | DeleteProjectionResponse403Type1 | Error | DeleteProjectionResponse500Type1 | Error | None:
    if response.status_code == 200:
        response_200 = cast(Any, None)
        return response_200

    if response.status_code == 401:
        def _parse_response_401(data: object) -> DeleteProjectionResponse401Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = DeleteProjectionResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 403:
        def _parse_response_403(data: object) -> DeleteProjectionResponse403Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_403_type_0 = Error.from_dict(data)



                return response_403_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_403_type_1 = DeleteProjectionResponse403Type1.from_dict(data)



            return response_403_type_1

        response_403 = _parse_response_403(response.json())

        return response_403

    if response.status_code == 500:
        def _parse_response_500(data: object) -> DeleteProjectionResponse500Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = DeleteProjectionResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[Any | DeleteProjectionResponse401Type1 | Error | DeleteProjectionResponse403Type1 | Error | DeleteProjectionResponse500Type1 | Error]:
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

) -> Response[Any | DeleteProjectionResponse401Type1 | Error | DeleteProjectionResponse403Type1 | Error | DeleteProjectionResponse500Type1 | Error]:
    """ Delete a query's saved (projected) results

     Deletes every row the query saved with `cursorType=projection`, in whichever saved-results index
    holds them (`projection_<ontology>`, or `projection` for rows saved by 0.12 and before). Works after
    the query itself has expired.

    Args:
        query_id (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Any | DeleteProjectionResponse401Type1 | Error | DeleteProjectionResponse403Type1 | Error | DeleteProjectionResponse500Type1 | Error]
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

) -> Any | DeleteProjectionResponse401Type1 | Error | DeleteProjectionResponse403Type1 | Error | DeleteProjectionResponse500Type1 | Error | None:
    """ Delete a query's saved (projected) results

     Deletes every row the query saved with `cursorType=projection`, in whichever saved-results index
    holds them (`projection_<ontology>`, or `projection` for rows saved by 0.12 and before). Works after
    the query itself has expired.

    Args:
        query_id (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Any | DeleteProjectionResponse401Type1 | Error | DeleteProjectionResponse403Type1 | Error | DeleteProjectionResponse500Type1 | Error
     """


    return sync_detailed(
        query_id=query_id,
client=client,

    ).parsed

async def asyncio_detailed(
    query_id: str,
    *,
    client: AuthenticatedClient | Client,

) -> Response[Any | DeleteProjectionResponse401Type1 | Error | DeleteProjectionResponse403Type1 | Error | DeleteProjectionResponse500Type1 | Error]:
    """ Delete a query's saved (projected) results

     Deletes every row the query saved with `cursorType=projection`, in whichever saved-results index
    holds them (`projection_<ontology>`, or `projection` for rows saved by 0.12 and before). Works after
    the query itself has expired.

    Args:
        query_id (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Any | DeleteProjectionResponse401Type1 | Error | DeleteProjectionResponse403Type1 | Error | DeleteProjectionResponse500Type1 | Error]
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

) -> Any | DeleteProjectionResponse401Type1 | Error | DeleteProjectionResponse403Type1 | Error | DeleteProjectionResponse500Type1 | Error | None:
    """ Delete a query's saved (projected) results

     Deletes every row the query saved with `cursorType=projection`, in whichever saved-results index
    holds them (`projection_<ontology>`, or `projection` for rows saved by 0.12 and before). Works after
    the query itself has expired.

    Args:
        query_id (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Any | DeleteProjectionResponse401Type1 | Error | DeleteProjectionResponse403Type1 | Error | DeleteProjectionResponse500Type1 | Error
     """


    return (await asyncio_detailed(
        query_id=query_id,
client=client,

    )).parsed
