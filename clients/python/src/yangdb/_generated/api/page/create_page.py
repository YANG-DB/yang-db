from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.create_page_request import CreatePageRequest
from ...models.create_page_response_400_type_1 import CreatePageResponse400Type1
from ...models.create_page_response_401_type_1 import CreatePageResponse401Type1
from ...models.create_page_response_404_type_1 import CreatePageResponse404Type1
from ...models.create_page_response_409_type_1 import CreatePageResponse409Type1
from ...models.create_page_response_422_type_1 import CreatePageResponse422Type1
from ...models.create_page_response_500_type_1 import CreatePageResponse500Type1
from ...models.error import Error
from ...models.page_resource_info_response import PageResourceInfoResponse
from typing import cast



def _get_kwargs(
    id: str,
    cursor_id: str,
    *,
    body: CreatePageRequest,

) -> dict[str, Any]:
    headers: dict[str, Any] = {}


    

    

    _kwargs: dict[str, Any] = {
        "method": "post",
        "url": "/query/{id}/cursor/{cursor_id}/page".format(id=quote(str(id), safe=""),cursor_id=quote(str(cursor_id), safe=""),),
    }

    _kwargs["json"] = body.to_dict()

    headers["Content-Type"] = "application/json"

    _kwargs["headers"] = headers
    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> CreatePageResponse400Type1 | Error | CreatePageResponse401Type1 | Error | CreatePageResponse404Type1 | Error | CreatePageResponse409Type1 | Error | CreatePageResponse422Type1 | Error | CreatePageResponse500Type1 | Error | PageResourceInfoResponse | None:
    if response.status_code == 201:
        response_201 = PageResourceInfoResponse.from_dict(response.json())



        return response_201

    if response.status_code == 400:
        def _parse_response_400(data: object) -> CreatePageResponse400Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_400_type_0 = Error.from_dict(data)



                return response_400_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_400_type_1 = CreatePageResponse400Type1.from_dict(data)



            return response_400_type_1

        response_400 = _parse_response_400(response.json())

        return response_400

    if response.status_code == 401:
        def _parse_response_401(data: object) -> CreatePageResponse401Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = CreatePageResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 404:
        def _parse_response_404(data: object) -> CreatePageResponse404Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_404_type_0 = Error.from_dict(data)



                return response_404_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_404_type_1 = CreatePageResponse404Type1.from_dict(data)



            return response_404_type_1

        response_404 = _parse_response_404(response.json())

        return response_404

    if response.status_code == 409:
        def _parse_response_409(data: object) -> CreatePageResponse409Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_409_type_0 = Error.from_dict(data)



                return response_409_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_409_type_1 = CreatePageResponse409Type1.from_dict(data)



            return response_409_type_1

        response_409 = _parse_response_409(response.json())

        return response_409

    if response.status_code == 422:
        def _parse_response_422(data: object) -> CreatePageResponse422Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_422_type_0 = Error.from_dict(data)



                return response_422_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_422_type_1 = CreatePageResponse422Type1.from_dict(data)



            return response_422_type_1

        response_422 = _parse_response_422(response.json())

        return response_422

    if response.status_code == 500:
        def _parse_response_500(data: object) -> CreatePageResponse500Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = CreatePageResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[CreatePageResponse400Type1 | Error | CreatePageResponse401Type1 | Error | CreatePageResponse404Type1 | Error | CreatePageResponse409Type1 | Error | CreatePageResponse422Type1 | Error | CreatePageResponse500Type1 | Error | PageResourceInfoResponse]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    id: str,
    cursor_id: str,
    *,
    client: AuthenticatedClient | Client,
    body: CreatePageRequest,

) -> Response[CreatePageResponse400Type1 | Error | CreatePageResponse401Type1 | Error | CreatePageResponse404Type1 | Error | CreatePageResponse409Type1 | Error | CreatePageResponse422Type1 | Error | CreatePageResponse500Type1 | Error | PageResourceInfoResponse]:
    """ Fetch the next page

    Args:
        id (str):
        cursor_id (str):
        body (CreatePageRequest):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[CreatePageResponse400Type1 | Error | CreatePageResponse401Type1 | Error | CreatePageResponse404Type1 | Error | CreatePageResponse409Type1 | Error | CreatePageResponse422Type1 | Error | CreatePageResponse500Type1 | Error | PageResourceInfoResponse]
     """


    kwargs = _get_kwargs(
        id=id,
cursor_id=cursor_id,
body=body,

    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)

def sync(
    id: str,
    cursor_id: str,
    *,
    client: AuthenticatedClient | Client,
    body: CreatePageRequest,

) -> CreatePageResponse400Type1 | Error | CreatePageResponse401Type1 | Error | CreatePageResponse404Type1 | Error | CreatePageResponse409Type1 | Error | CreatePageResponse422Type1 | Error | CreatePageResponse500Type1 | Error | PageResourceInfoResponse | None:
    """ Fetch the next page

    Args:
        id (str):
        cursor_id (str):
        body (CreatePageRequest):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        CreatePageResponse400Type1 | Error | CreatePageResponse401Type1 | Error | CreatePageResponse404Type1 | Error | CreatePageResponse409Type1 | Error | CreatePageResponse422Type1 | Error | CreatePageResponse500Type1 | Error | PageResourceInfoResponse
     """


    return sync_detailed(
        id=id,
cursor_id=cursor_id,
client=client,
body=body,

    ).parsed

async def asyncio_detailed(
    id: str,
    cursor_id: str,
    *,
    client: AuthenticatedClient | Client,
    body: CreatePageRequest,

) -> Response[CreatePageResponse400Type1 | Error | CreatePageResponse401Type1 | Error | CreatePageResponse404Type1 | Error | CreatePageResponse409Type1 | Error | CreatePageResponse422Type1 | Error | CreatePageResponse500Type1 | Error | PageResourceInfoResponse]:
    """ Fetch the next page

    Args:
        id (str):
        cursor_id (str):
        body (CreatePageRequest):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[CreatePageResponse400Type1 | Error | CreatePageResponse401Type1 | Error | CreatePageResponse404Type1 | Error | CreatePageResponse409Type1 | Error | CreatePageResponse422Type1 | Error | CreatePageResponse500Type1 | Error | PageResourceInfoResponse]
     """


    kwargs = _get_kwargs(
        id=id,
cursor_id=cursor_id,
body=body,

    )

    response = await client.get_async_httpx_client().request(
        **kwargs
    )

    return _build_response(client=client, response=response)

async def asyncio(
    id: str,
    cursor_id: str,
    *,
    client: AuthenticatedClient | Client,
    body: CreatePageRequest,

) -> CreatePageResponse400Type1 | Error | CreatePageResponse401Type1 | Error | CreatePageResponse404Type1 | Error | CreatePageResponse409Type1 | Error | CreatePageResponse422Type1 | Error | CreatePageResponse500Type1 | Error | PageResourceInfoResponse | None:
    """ Fetch the next page

    Args:
        id (str):
        cursor_id (str):
        body (CreatePageRequest):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        CreatePageResponse400Type1 | Error | CreatePageResponse401Type1 | Error | CreatePageResponse404Type1 | Error | CreatePageResponse409Type1 | Error | CreatePageResponse422Type1 | Error | CreatePageResponse500Type1 | Error | PageResourceInfoResponse
     """


    return (await asyncio_detailed(
        id=id,
cursor_id=cursor_id,
client=client,
body=body,

    )).parsed
