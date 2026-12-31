from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.create_v1_query_response_400_type_1 import CreateV1QueryResponse400Type1
from ...models.create_v1_query_response_401_type_1 import CreateV1QueryResponse401Type1
from ...models.create_v1_query_response_409_type_1 import CreateV1QueryResponse409Type1
from ...models.create_v1_query_response_422_type_1 import CreateV1QueryResponse422Type1
from ...models.create_v1_query_response_500_type_1 import CreateV1QueryResponse500Type1
from ...models.error import Error
from ...models.query_request import QueryRequest
from ...models.query_resource_info_response import QueryResourceInfoResponse
from typing import cast



def _get_kwargs(
    *,
    body: QueryRequest,

) -> dict[str, Any]:
    headers: dict[str, Any] = {}


    

    

    _kwargs: dict[str, Any] = {
        "method": "post",
        "url": "/query/v1",
    }

    _kwargs["json"] = body.to_dict()

    headers["Content-Type"] = "application/json"

    _kwargs["headers"] = headers
    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> CreateV1QueryResponse400Type1 | Error | CreateV1QueryResponse401Type1 | Error | CreateV1QueryResponse409Type1 | Error | CreateV1QueryResponse422Type1 | Error | CreateV1QueryResponse500Type1 | Error | QueryResourceInfoResponse | None:
    if response.status_code == 201:
        response_201 = QueryResourceInfoResponse.from_dict(response.json())



        return response_201

    if response.status_code == 400:
        def _parse_response_400(data: object) -> CreateV1QueryResponse400Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_400_type_0 = Error.from_dict(data)



                return response_400_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_400_type_1 = CreateV1QueryResponse400Type1.from_dict(data)



            return response_400_type_1

        response_400 = _parse_response_400(response.json())

        return response_400

    if response.status_code == 401:
        def _parse_response_401(data: object) -> CreateV1QueryResponse401Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = CreateV1QueryResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 409:
        def _parse_response_409(data: object) -> CreateV1QueryResponse409Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_409_type_0 = Error.from_dict(data)



                return response_409_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_409_type_1 = CreateV1QueryResponse409Type1.from_dict(data)



            return response_409_type_1

        response_409 = _parse_response_409(response.json())

        return response_409

    if response.status_code == 422:
        def _parse_response_422(data: object) -> CreateV1QueryResponse422Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_422_type_0 = Error.from_dict(data)



                return response_422_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_422_type_1 = CreateV1QueryResponse422Type1.from_dict(data)



            return response_422_type_1

        response_422 = _parse_response_422(response.json())

        return response_422

    if response.status_code == 500:
        def _parse_response_500(data: object) -> CreateV1QueryResponse500Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = CreateV1QueryResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[CreateV1QueryResponse400Type1 | Error | CreateV1QueryResponse401Type1 | Error | CreateV1QueryResponse409Type1 | Error | CreateV1QueryResponse422Type1 | Error | CreateV1QueryResponse500Type1 | Error | QueryResourceInfoResponse]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    *,
    client: AuthenticatedClient | Client,
    body: QueryRequest,

) -> Response[CreateV1QueryResponse400Type1 | Error | CreateV1QueryResponse401Type1 | Error | CreateV1QueryResponse409Type1 | Error | CreateV1QueryResponse422Type1 | Error | CreateV1QueryResponse500Type1 | Error | QueryResourceInfoResponse]:
    """ submit a (V1) query request

     submit a query to the engine

    Args:
        body (QueryRequest):  Example: {'id': '1', 'name': 'Q1', 'query': {'ont': 'Dragons',
            'elements': [{'type': 'Start', 'eNum': 0, 'next': 1}, {'type': 'ETyped', 'eNum': 1,
            'next': 2, 'eTag': 'A', 'eType': 'Person'}, {'eNum': 2, 'type': 'Quant1', 'qType': 'all',
            'next': [3, 5]}, {'type': 'Rel', 'dir': 'R', 'eNum': 3, 'next': 4, 'rType': 'Know'},
            {'type': 'ETyped', 'eNum': 4, 'eTag': 'B', 'eType': 'Person'}, {'type': 'Rel', 'dir': 'R',
            'eNum': 5, 'next': 6, 'rType': 'Know'}, {'type': 'ETyped', 'eNum': 6, 'eTag': 'Ev',
            'eType': 'Person'}]}, 'createCursorRequest': {'maxExecutionTime': 600000, 'cursorType':
            'LogicalGraphCursorRequest', 'format': 'XML', 'createPageRequest': {'pageSize': 100,
            'fetch': False}, 'include': 'all'}}.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[CreateV1QueryResponse400Type1 | Error | CreateV1QueryResponse401Type1 | Error | CreateV1QueryResponse409Type1 | Error | CreateV1QueryResponse422Type1 | Error | CreateV1QueryResponse500Type1 | Error | QueryResourceInfoResponse]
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
    body: QueryRequest,

) -> CreateV1QueryResponse400Type1 | Error | CreateV1QueryResponse401Type1 | Error | CreateV1QueryResponse409Type1 | Error | CreateV1QueryResponse422Type1 | Error | CreateV1QueryResponse500Type1 | Error | QueryResourceInfoResponse | None:
    """ submit a (V1) query request

     submit a query to the engine

    Args:
        body (QueryRequest):  Example: {'id': '1', 'name': 'Q1', 'query': {'ont': 'Dragons',
            'elements': [{'type': 'Start', 'eNum': 0, 'next': 1}, {'type': 'ETyped', 'eNum': 1,
            'next': 2, 'eTag': 'A', 'eType': 'Person'}, {'eNum': 2, 'type': 'Quant1', 'qType': 'all',
            'next': [3, 5]}, {'type': 'Rel', 'dir': 'R', 'eNum': 3, 'next': 4, 'rType': 'Know'},
            {'type': 'ETyped', 'eNum': 4, 'eTag': 'B', 'eType': 'Person'}, {'type': 'Rel', 'dir': 'R',
            'eNum': 5, 'next': 6, 'rType': 'Know'}, {'type': 'ETyped', 'eNum': 6, 'eTag': 'Ev',
            'eType': 'Person'}]}, 'createCursorRequest': {'maxExecutionTime': 600000, 'cursorType':
            'LogicalGraphCursorRequest', 'format': 'XML', 'createPageRequest': {'pageSize': 100,
            'fetch': False}, 'include': 'all'}}.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        CreateV1QueryResponse400Type1 | Error | CreateV1QueryResponse401Type1 | Error | CreateV1QueryResponse409Type1 | Error | CreateV1QueryResponse422Type1 | Error | CreateV1QueryResponse500Type1 | Error | QueryResourceInfoResponse
     """


    return sync_detailed(
        client=client,
body=body,

    ).parsed

async def asyncio_detailed(
    *,
    client: AuthenticatedClient | Client,
    body: QueryRequest,

) -> Response[CreateV1QueryResponse400Type1 | Error | CreateV1QueryResponse401Type1 | Error | CreateV1QueryResponse409Type1 | Error | CreateV1QueryResponse422Type1 | Error | CreateV1QueryResponse500Type1 | Error | QueryResourceInfoResponse]:
    """ submit a (V1) query request

     submit a query to the engine

    Args:
        body (QueryRequest):  Example: {'id': '1', 'name': 'Q1', 'query': {'ont': 'Dragons',
            'elements': [{'type': 'Start', 'eNum': 0, 'next': 1}, {'type': 'ETyped', 'eNum': 1,
            'next': 2, 'eTag': 'A', 'eType': 'Person'}, {'eNum': 2, 'type': 'Quant1', 'qType': 'all',
            'next': [3, 5]}, {'type': 'Rel', 'dir': 'R', 'eNum': 3, 'next': 4, 'rType': 'Know'},
            {'type': 'ETyped', 'eNum': 4, 'eTag': 'B', 'eType': 'Person'}, {'type': 'Rel', 'dir': 'R',
            'eNum': 5, 'next': 6, 'rType': 'Know'}, {'type': 'ETyped', 'eNum': 6, 'eTag': 'Ev',
            'eType': 'Person'}]}, 'createCursorRequest': {'maxExecutionTime': 600000, 'cursorType':
            'LogicalGraphCursorRequest', 'format': 'XML', 'createPageRequest': {'pageSize': 100,
            'fetch': False}, 'include': 'all'}}.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[CreateV1QueryResponse400Type1 | Error | CreateV1QueryResponse401Type1 | Error | CreateV1QueryResponse409Type1 | Error | CreateV1QueryResponse422Type1 | Error | CreateV1QueryResponse500Type1 | Error | QueryResourceInfoResponse]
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
    body: QueryRequest,

) -> CreateV1QueryResponse400Type1 | Error | CreateV1QueryResponse401Type1 | Error | CreateV1QueryResponse409Type1 | Error | CreateV1QueryResponse422Type1 | Error | CreateV1QueryResponse500Type1 | Error | QueryResourceInfoResponse | None:
    """ submit a (V1) query request

     submit a query to the engine

    Args:
        body (QueryRequest):  Example: {'id': '1', 'name': 'Q1', 'query': {'ont': 'Dragons',
            'elements': [{'type': 'Start', 'eNum': 0, 'next': 1}, {'type': 'ETyped', 'eNum': 1,
            'next': 2, 'eTag': 'A', 'eType': 'Person'}, {'eNum': 2, 'type': 'Quant1', 'qType': 'all',
            'next': [3, 5]}, {'type': 'Rel', 'dir': 'R', 'eNum': 3, 'next': 4, 'rType': 'Know'},
            {'type': 'ETyped', 'eNum': 4, 'eTag': 'B', 'eType': 'Person'}, {'type': 'Rel', 'dir': 'R',
            'eNum': 5, 'next': 6, 'rType': 'Know'}, {'type': 'ETyped', 'eNum': 6, 'eTag': 'Ev',
            'eType': 'Person'}]}, 'createCursorRequest': {'maxExecutionTime': 600000, 'cursorType':
            'LogicalGraphCursorRequest', 'format': 'XML', 'createPageRequest': {'pageSize': 100,
            'fetch': False}, 'include': 'all'}}.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        CreateV1QueryResponse400Type1 | Error | CreateV1QueryResponse401Type1 | Error | CreateV1QueryResponse409Type1 | Error | CreateV1QueryResponse422Type1 | Error | CreateV1QueryResponse500Type1 | Error | QueryResourceInfoResponse
     """


    return (await asyncio_detailed(
        client=client,
body=body,

    )).parsed
