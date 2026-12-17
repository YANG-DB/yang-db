from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.content_response import ContentResponse
from ...models.error import Error
from ...models.next_page_data_response_400_type_1 import NextPageDataResponse400Type1
from ...models.next_page_data_response_401_type_1 import NextPageDataResponse401Type1
from ...models.next_page_data_response_404_type_1 import NextPageDataResponse404Type1
from ...models.next_page_data_response_409_type_1 import NextPageDataResponse409Type1
from ...models.next_page_data_response_422_type_1 import NextPageDataResponse422Type1
from ...models.next_page_data_response_500_type_1 import NextPageDataResponse500Type1
from ...types import UNSET, Unset
from typing import cast



def _get_kwargs(
    query_id: str,
    cursor_id: str,
    *,
    page_size: int,
    delete_page: bool,
    profile: bool | Unset = False,

) -> dict[str, Any]:
    

    

    params: dict[str, Any] = {}

    params["pageSize"] = page_size

    params["deletePage"] = delete_page

    params["profile"] = profile


    params = {k: v for k, v in params.items() if v is not UNSET and v is not None}


    _kwargs: dict[str, Any] = {
        "method": "get",
        "url": "/query/{query_id}/cursor/{cursor_id}/nextPageData".format(query_id=quote(str(query_id), safe=""),cursor_id=quote(str(cursor_id), safe=""),),
        "params": params,
    }


    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> ContentResponse | Error | NextPageDataResponse400Type1 | Error | NextPageDataResponse401Type1 | Error | NextPageDataResponse404Type1 | Error | NextPageDataResponse409Type1 | Error | NextPageDataResponse422Type1 | Error | NextPageDataResponse500Type1 | None:
    if response.status_code == 200:
        response_200 = ContentResponse.from_dict(response.json())



        return response_200

    if response.status_code == 400:
        def _parse_response_400(data: object) -> Error | NextPageDataResponse400Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_400_type_0 = Error.from_dict(data)



                return response_400_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_400_type_1 = NextPageDataResponse400Type1.from_dict(data)



            return response_400_type_1

        response_400 = _parse_response_400(response.json())

        return response_400

    if response.status_code == 401:
        def _parse_response_401(data: object) -> Error | NextPageDataResponse401Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = NextPageDataResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 404:
        def _parse_response_404(data: object) -> Error | NextPageDataResponse404Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_404_type_0 = Error.from_dict(data)



                return response_404_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_404_type_1 = NextPageDataResponse404Type1.from_dict(data)



            return response_404_type_1

        response_404 = _parse_response_404(response.json())

        return response_404

    if response.status_code == 409:
        def _parse_response_409(data: object) -> Error | NextPageDataResponse409Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_409_type_0 = Error.from_dict(data)



                return response_409_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_409_type_1 = NextPageDataResponse409Type1.from_dict(data)



            return response_409_type_1

        response_409 = _parse_response_409(response.json())

        return response_409

    if response.status_code == 422:
        def _parse_response_422(data: object) -> Error | NextPageDataResponse422Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_422_type_0 = Error.from_dict(data)



                return response_422_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_422_type_1 = NextPageDataResponse422Type1.from_dict(data)



            return response_422_type_1

        response_422 = _parse_response_422(response.json())

        return response_422

    if response.status_code == 500:
        def _parse_response_500(data: object) -> Error | NextPageDataResponse500Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = NextPageDataResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[ContentResponse | Error | NextPageDataResponse400Type1 | Error | NextPageDataResponse401Type1 | Error | NextPageDataResponse404Type1 | Error | NextPageDataResponse409Type1 | Error | NextPageDataResponse422Type1 | Error | NextPageDataResponse500Type1]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    query_id: str,
    cursor_id: str,
    *,
    client: AuthenticatedClient | Client,
    page_size: int,
    delete_page: bool,
    profile: bool | Unset = False,

) -> Response[ContentResponse | Error | NextPageDataResponse400Type1 | Error | NextPageDataResponse401Type1 | Error | NextPageDataResponse404Type1 | Error | NextPageDataResponse409Type1 | Error | NextPageDataResponse422Type1 | Error | NextPageDataResponse500Type1]:
    """ Fetch Next Page data

     Fetch Next Page data with given size

    Args:
        query_id (str):
        cursor_id (str):
        page_size (int):
        delete_page (bool):
        profile (bool | Unset):  Default: False.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[ContentResponse | Error | NextPageDataResponse400Type1 | Error | NextPageDataResponse401Type1 | Error | NextPageDataResponse404Type1 | Error | NextPageDataResponse409Type1 | Error | NextPageDataResponse422Type1 | Error | NextPageDataResponse500Type1]
     """


    kwargs = _get_kwargs(
        query_id=query_id,
cursor_id=cursor_id,
page_size=page_size,
delete_page=delete_page,
profile=profile,

    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)

def sync(
    query_id: str,
    cursor_id: str,
    *,
    client: AuthenticatedClient | Client,
    page_size: int,
    delete_page: bool,
    profile: bool | Unset = False,

) -> ContentResponse | Error | NextPageDataResponse400Type1 | Error | NextPageDataResponse401Type1 | Error | NextPageDataResponse404Type1 | Error | NextPageDataResponse409Type1 | Error | NextPageDataResponse422Type1 | Error | NextPageDataResponse500Type1 | None:
    """ Fetch Next Page data

     Fetch Next Page data with given size

    Args:
        query_id (str):
        cursor_id (str):
        page_size (int):
        delete_page (bool):
        profile (bool | Unset):  Default: False.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        ContentResponse | Error | NextPageDataResponse400Type1 | Error | NextPageDataResponse401Type1 | Error | NextPageDataResponse404Type1 | Error | NextPageDataResponse409Type1 | Error | NextPageDataResponse422Type1 | Error | NextPageDataResponse500Type1
     """


    return sync_detailed(
        query_id=query_id,
cursor_id=cursor_id,
client=client,
page_size=page_size,
delete_page=delete_page,
profile=profile,

    ).parsed

async def asyncio_detailed(
    query_id: str,
    cursor_id: str,
    *,
    client: AuthenticatedClient | Client,
    page_size: int,
    delete_page: bool,
    profile: bool | Unset = False,

) -> Response[ContentResponse | Error | NextPageDataResponse400Type1 | Error | NextPageDataResponse401Type1 | Error | NextPageDataResponse404Type1 | Error | NextPageDataResponse409Type1 | Error | NextPageDataResponse422Type1 | Error | NextPageDataResponse500Type1]:
    """ Fetch Next Page data

     Fetch Next Page data with given size

    Args:
        query_id (str):
        cursor_id (str):
        page_size (int):
        delete_page (bool):
        profile (bool | Unset):  Default: False.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[ContentResponse | Error | NextPageDataResponse400Type1 | Error | NextPageDataResponse401Type1 | Error | NextPageDataResponse404Type1 | Error | NextPageDataResponse409Type1 | Error | NextPageDataResponse422Type1 | Error | NextPageDataResponse500Type1]
     """


    kwargs = _get_kwargs(
        query_id=query_id,
cursor_id=cursor_id,
page_size=page_size,
delete_page=delete_page,
profile=profile,

    )

    response = await client.get_async_httpx_client().request(
        **kwargs
    )

    return _build_response(client=client, response=response)

async def asyncio(
    query_id: str,
    cursor_id: str,
    *,
    client: AuthenticatedClient | Client,
    page_size: int,
    delete_page: bool,
    profile: bool | Unset = False,

) -> ContentResponse | Error | NextPageDataResponse400Type1 | Error | NextPageDataResponse401Type1 | Error | NextPageDataResponse404Type1 | Error | NextPageDataResponse409Type1 | Error | NextPageDataResponse422Type1 | Error | NextPageDataResponse500Type1 | None:
    """ Fetch Next Page data

     Fetch Next Page data with given size

    Args:
        query_id (str):
        cursor_id (str):
        page_size (int):
        delete_page (bool):
        profile (bool | Unset):  Default: False.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        ContentResponse | Error | NextPageDataResponse400Type1 | Error | NextPageDataResponse401Type1 | Error | NextPageDataResponse404Type1 | Error | NextPageDataResponse409Type1 | Error | NextPageDataResponse422Type1 | Error | NextPageDataResponse500Type1
     """


    return (await asyncio_detailed(
        query_id=query_id,
cursor_id=cursor_id,
client=client,
page_size=page_size,
delete_page=delete_page,
profile=profile,

    )).parsed
