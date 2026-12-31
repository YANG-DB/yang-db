from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.call_stored_query_response_401_type_1 import CallStoredQueryResponse401Type1
from ...models.call_stored_query_response_409_type_1 import CallStoredQueryResponse409Type1
from ...models.call_stored_query_response_500_type_1 import CallStoredQueryResponse500Type1
from ...models.error import Error
from ...models.execute_stored_query_request import ExecuteStoredQueryRequest
from ...models.query_resource_info_response import QueryResourceInfoResponse
from typing import cast



def _get_kwargs(
    *,
    body: ExecuteStoredQueryRequest,

) -> dict[str, Any]:
    headers: dict[str, Any] = {}


    

    

    _kwargs: dict[str, Any] = {
        "method": "post",
        "url": "/query/call",
    }

    _kwargs["json"] = body.to_dict()

    headers["Content-Type"] = "application/json"

    _kwargs["headers"] = headers
    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> CallStoredQueryResponse401Type1 | Error | CallStoredQueryResponse409Type1 | Error | CallStoredQueryResponse500Type1 | Error | QueryResourceInfoResponse | None:
    if response.status_code == 201:
        response_201 = QueryResourceInfoResponse.from_dict(response.json())



        return response_201

    if response.status_code == 401:
        def _parse_response_401(data: object) -> CallStoredQueryResponse401Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = CallStoredQueryResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 409:
        def _parse_response_409(data: object) -> CallStoredQueryResponse409Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_409_type_0 = Error.from_dict(data)



                return response_409_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_409_type_1 = CallStoredQueryResponse409Type1.from_dict(data)



            return response_409_type_1

        response_409 = _parse_response_409(response.json())

        return response_409

    if response.status_code == 500:
        def _parse_response_500(data: object) -> CallStoredQueryResponse500Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = CallStoredQueryResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[CallStoredQueryResponse401Type1 | Error | CallStoredQueryResponse409Type1 | Error | CallStoredQueryResponse500Type1 | Error | QueryResourceInfoResponse]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    *,
    client: AuthenticatedClient | Client,
    body: ExecuteStoredQueryRequest,

) -> Response[CallStoredQueryResponse401Type1 | Error | CallStoredQueryResponse409Type1 | Error | CallStoredQueryResponse500Type1 | Error | QueryResourceInfoResponse]:
    """ Run a stored (parameterized) query with parameter values

    Args:
        body (ExecuteStoredQueryRequest):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[CallStoredQueryResponse401Type1 | Error | CallStoredQueryResponse409Type1 | Error | CallStoredQueryResponse500Type1 | Error | QueryResourceInfoResponse]
     """


    kwargs = _get_kwargs(
        body=body,

    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)

def sync(
    *,
    client: AuthenticatedClient | Client,
    body: ExecuteStoredQueryRequest,

) -> CallStoredQueryResponse401Type1 | Error | CallStoredQueryResponse409Type1 | Error | CallStoredQueryResponse500Type1 | Error | QueryResourceInfoResponse | None:
    """ Run a stored (parameterized) query with parameter values

    Args:
        body (ExecuteStoredQueryRequest):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        CallStoredQueryResponse401Type1 | Error | CallStoredQueryResponse409Type1 | Error | CallStoredQueryResponse500Type1 | Error | QueryResourceInfoResponse
     """


    return sync_detailed(
        client=client,
body=body,

    ).parsed

async def asyncio_detailed(
    *,
    client: AuthenticatedClient | Client,
    body: ExecuteStoredQueryRequest,

) -> Response[CallStoredQueryResponse401Type1 | Error | CallStoredQueryResponse409Type1 | Error | CallStoredQueryResponse500Type1 | Error | QueryResourceInfoResponse]:
    """ Run a stored (parameterized) query with parameter values

    Args:
        body (ExecuteStoredQueryRequest):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[CallStoredQueryResponse401Type1 | Error | CallStoredQueryResponse409Type1 | Error | CallStoredQueryResponse500Type1 | Error | QueryResourceInfoResponse]
     """


    kwargs = _get_kwargs(
        body=body,

    )

    response = await client.get_async_httpx_client().request(
        **kwargs
    )

    return _build_response(client=client, response=response)

async def asyncio(
    *,
    client: AuthenticatedClient | Client,
    body: ExecuteStoredQueryRequest,

) -> CallStoredQueryResponse401Type1 | Error | CallStoredQueryResponse409Type1 | Error | CallStoredQueryResponse500Type1 | Error | QueryResourceInfoResponse | None:
    """ Run a stored (parameterized) query with parameter values

    Args:
        body (ExecuteStoredQueryRequest):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        CallStoredQueryResponse401Type1 | Error | CallStoredQueryResponse409Type1 | Error | CallStoredQueryResponse500Type1 | Error | QueryResourceInfoResponse
     """


    return (await asyncio_detailed(
        client=client,
body=body,

    )).parsed
