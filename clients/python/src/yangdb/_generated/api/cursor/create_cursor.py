from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.create_cursor_cursor_type import CreateCursorCursorType
from ...models.create_cursor_request import CreateCursorRequest
from ...models.create_cursor_response_400_type_1 import CreateCursorResponse400Type1
from ...models.create_cursor_response_401_type_1 import CreateCursorResponse401Type1
from ...models.create_cursor_response_404_type_1 import CreateCursorResponse404Type1
from ...models.create_cursor_response_409_type_1 import CreateCursorResponse409Type1
from ...models.create_cursor_response_500_type_1 import CreateCursorResponse500Type1
from ...models.error import Error
from ...models.query_info import QueryInfo
from ...types import UNSET, Unset
from typing import cast



def _get_kwargs(
    id: str,
    *,
    body: CreateCursorRequest,
    page_size: int | Unset = UNSET,
    cursor_type: CreateCursorCursorType | Unset = UNSET,

) -> dict[str, Any]:
    headers: dict[str, Any] = {}


    

    params: dict[str, Any] = {}

    params["pageSize"] = page_size

    json_cursor_type: str | Unset = UNSET
    if not isinstance(cursor_type, Unset):
        json_cursor_type = cursor_type.value

    params["cursorType"] = json_cursor_type


    params = {k: v for k, v in params.items() if v is not UNSET and v is not None}


    _kwargs: dict[str, Any] = {
        "method": "post",
        "url": "/query/{id}/cursor".format(id=quote(str(id), safe=""),),
        "params": params,
    }

    _kwargs["json"] = body.to_dict()

    headers["Content-Type"] = "application/json"

    _kwargs["headers"] = headers
    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> CreateCursorResponse400Type1 | Error | CreateCursorResponse401Type1 | Error | CreateCursorResponse404Type1 | Error | CreateCursorResponse409Type1 | Error | CreateCursorResponse500Type1 | Error | QueryInfo | None:
    if response.status_code == 201:
        response_201 = QueryInfo.from_dict(response.json())



        return response_201

    if response.status_code == 400:
        def _parse_response_400(data: object) -> CreateCursorResponse400Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_400_type_0 = Error.from_dict(data)



                return response_400_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_400_type_1 = CreateCursorResponse400Type1.from_dict(data)



            return response_400_type_1

        response_400 = _parse_response_400(response.json())

        return response_400

    if response.status_code == 401:
        def _parse_response_401(data: object) -> CreateCursorResponse401Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = CreateCursorResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 404:
        def _parse_response_404(data: object) -> CreateCursorResponse404Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_404_type_0 = Error.from_dict(data)



                return response_404_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_404_type_1 = CreateCursorResponse404Type1.from_dict(data)



            return response_404_type_1

        response_404 = _parse_response_404(response.json())

        return response_404

    if response.status_code == 409:
        def _parse_response_409(data: object) -> CreateCursorResponse409Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_409_type_0 = Error.from_dict(data)



                return response_409_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_409_type_1 = CreateCursorResponse409Type1.from_dict(data)



            return response_409_type_1

        response_409 = _parse_response_409(response.json())

        return response_409

    if response.status_code == 500:
        def _parse_response_500(data: object) -> CreateCursorResponse500Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = CreateCursorResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[CreateCursorResponse400Type1 | Error | CreateCursorResponse401Type1 | Error | CreateCursorResponse404Type1 | Error | CreateCursorResponse409Type1 | Error | CreateCursorResponse500Type1 | Error | QueryInfo]:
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
    body: CreateCursorRequest,
    page_size: int | Unset = UNSET,
    cursor_type: CreateCursorCursorType | Unset = UNSET,

) -> Response[CreateCursorResponse400Type1 | Error | CreateCursorResponse401Type1 | Error | CreateCursorResponse404Type1 | Error | CreateCursorResponse409Type1 | Error | CreateCursorResponse500Type1 | Error | QueryInfo]:
    """ Create cursor

     Create cursor for query Id

    Args:
        id (str):
        page_size (int | Unset):
        cursor_type (CreateCursorCursorType | Unset):
        body (CreateCursorRequest):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[CreateCursorResponse400Type1 | Error | CreateCursorResponse401Type1 | Error | CreateCursorResponse404Type1 | Error | CreateCursorResponse409Type1 | Error | CreateCursorResponse500Type1 | Error | QueryInfo]
     """


    kwargs = _get_kwargs(
        id=id,
body=body,
page_size=page_size,
cursor_type=cursor_type,

    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)

def sync(
    id: str,
    *,
    client: AuthenticatedClient | Client,
    body: CreateCursorRequest,
    page_size: int | Unset = UNSET,
    cursor_type: CreateCursorCursorType | Unset = UNSET,

) -> CreateCursorResponse400Type1 | Error | CreateCursorResponse401Type1 | Error | CreateCursorResponse404Type1 | Error | CreateCursorResponse409Type1 | Error | CreateCursorResponse500Type1 | Error | QueryInfo | None:
    """ Create cursor

     Create cursor for query Id

    Args:
        id (str):
        page_size (int | Unset):
        cursor_type (CreateCursorCursorType | Unset):
        body (CreateCursorRequest):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        CreateCursorResponse400Type1 | Error | CreateCursorResponse401Type1 | Error | CreateCursorResponse404Type1 | Error | CreateCursorResponse409Type1 | Error | CreateCursorResponse500Type1 | Error | QueryInfo
     """


    return sync_detailed(
        id=id,
client=client,
body=body,
page_size=page_size,
cursor_type=cursor_type,

    ).parsed

async def asyncio_detailed(
    id: str,
    *,
    client: AuthenticatedClient | Client,
    body: CreateCursorRequest,
    page_size: int | Unset = UNSET,
    cursor_type: CreateCursorCursorType | Unset = UNSET,

) -> Response[CreateCursorResponse400Type1 | Error | CreateCursorResponse401Type1 | Error | CreateCursorResponse404Type1 | Error | CreateCursorResponse409Type1 | Error | CreateCursorResponse500Type1 | Error | QueryInfo]:
    """ Create cursor

     Create cursor for query Id

    Args:
        id (str):
        page_size (int | Unset):
        cursor_type (CreateCursorCursorType | Unset):
        body (CreateCursorRequest):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[CreateCursorResponse400Type1 | Error | CreateCursorResponse401Type1 | Error | CreateCursorResponse404Type1 | Error | CreateCursorResponse409Type1 | Error | CreateCursorResponse500Type1 | Error | QueryInfo]
     """


    kwargs = _get_kwargs(
        id=id,
body=body,
page_size=page_size,
cursor_type=cursor_type,

    )

    response = await client.get_async_httpx_client().request(
        **kwargs
    )

    return _build_response(client=client, response=response)

async def asyncio(
    id: str,
    *,
    client: AuthenticatedClient | Client,
    body: CreateCursorRequest,
    page_size: int | Unset = UNSET,
    cursor_type: CreateCursorCursorType | Unset = UNSET,

) -> CreateCursorResponse400Type1 | Error | CreateCursorResponse401Type1 | Error | CreateCursorResponse404Type1 | Error | CreateCursorResponse409Type1 | Error | CreateCursorResponse500Type1 | Error | QueryInfo | None:
    """ Create cursor

     Create cursor for query Id

    Args:
        id (str):
        page_size (int | Unset):
        cursor_type (CreateCursorCursorType | Unset):
        body (CreateCursorRequest):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        CreateCursorResponse400Type1 | Error | CreateCursorResponse401Type1 | Error | CreateCursorResponse404Type1 | Error | CreateCursorResponse409Type1 | Error | CreateCursorResponse500Type1 | Error | QueryInfo
     """


    return (await asyncio_detailed(
        id=id,
client=client,
body=body,
page_size=page_size,
cursor_type=cursor_type,

    )).parsed
