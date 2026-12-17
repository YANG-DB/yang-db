from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.content_response import ContentResponse
from ...models.error import Error
from ...models.get_page_data_formatted_response_401_type_1 import GetPageDataFormattedResponse401Type1
from ...models.get_page_data_formatted_response_404_type_1 import GetPageDataFormattedResponse404Type1
from ...models.get_page_data_formatted_response_500_type_1 import GetPageDataFormattedResponse500Type1
from typing import cast



def _get_kwargs(
    id: str,
    cursor_id: str,
    page_id: str,
    format_: str,

) -> dict[str, Any]:
    

    

    

    _kwargs: dict[str, Any] = {
        "method": "get",
        "url": "/query/{id}/cursor/{cursor_id}/page/{page_id}/format/{format_}/data".format(id=quote(str(id), safe=""),cursor_id=quote(str(cursor_id), safe=""),page_id=quote(str(page_id), safe=""),format_=quote(str(format_), safe=""),),
    }


    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> ContentResponse | Error | GetPageDataFormattedResponse401Type1 | Error | GetPageDataFormattedResponse404Type1 | Error | GetPageDataFormattedResponse500Type1 | None:
    if response.status_code == 200:
        response_200 = ContentResponse.from_dict(response.json())



        return response_200

    if response.status_code == 401:
        def _parse_response_401(data: object) -> Error | GetPageDataFormattedResponse401Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = GetPageDataFormattedResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 404:
        def _parse_response_404(data: object) -> Error | GetPageDataFormattedResponse404Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_404_type_0 = Error.from_dict(data)



                return response_404_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_404_type_1 = GetPageDataFormattedResponse404Type1.from_dict(data)



            return response_404_type_1

        response_404 = _parse_response_404(response.json())

        return response_404

    if response.status_code == 500:
        def _parse_response_500(data: object) -> Error | GetPageDataFormattedResponse500Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = GetPageDataFormattedResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[ContentResponse | Error | GetPageDataFormattedResponse401Type1 | Error | GetPageDataFormattedResponse404Type1 | Error | GetPageDataFormattedResponse500Type1]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    id: str,
    cursor_id: str,
    page_id: str,
    format_: str,
    *,
    client: AuthenticatedClient | Client,

) -> Response[ContentResponse | Error | GetPageDataFormattedResponse401Type1 | Error | GetPageDataFormattedResponse404Type1 | Error | GetPageDataFormattedResponse500Type1]:
    """ Fetch Page data with format

     Fetch Page data with format

    Args:
        id (str):
        cursor_id (str):
        page_id (str):
        format_ (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[ContentResponse | Error | GetPageDataFormattedResponse401Type1 | Error | GetPageDataFormattedResponse404Type1 | Error | GetPageDataFormattedResponse500Type1]
     """


    kwargs = _get_kwargs(
        id=id,
cursor_id=cursor_id,
page_id=page_id,
format_=format_,

    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)

def sync(
    id: str,
    cursor_id: str,
    page_id: str,
    format_: str,
    *,
    client: AuthenticatedClient | Client,

) -> ContentResponse | Error | GetPageDataFormattedResponse401Type1 | Error | GetPageDataFormattedResponse404Type1 | Error | GetPageDataFormattedResponse500Type1 | None:
    """ Fetch Page data with format

     Fetch Page data with format

    Args:
        id (str):
        cursor_id (str):
        page_id (str):
        format_ (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        ContentResponse | Error | GetPageDataFormattedResponse401Type1 | Error | GetPageDataFormattedResponse404Type1 | Error | GetPageDataFormattedResponse500Type1
     """


    return sync_detailed(
        id=id,
cursor_id=cursor_id,
page_id=page_id,
format_=format_,
client=client,

    ).parsed

async def asyncio_detailed(
    id: str,
    cursor_id: str,
    page_id: str,
    format_: str,
    *,
    client: AuthenticatedClient | Client,

) -> Response[ContentResponse | Error | GetPageDataFormattedResponse401Type1 | Error | GetPageDataFormattedResponse404Type1 | Error | GetPageDataFormattedResponse500Type1]:
    """ Fetch Page data with format

     Fetch Page data with format

    Args:
        id (str):
        cursor_id (str):
        page_id (str):
        format_ (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[ContentResponse | Error | GetPageDataFormattedResponse401Type1 | Error | GetPageDataFormattedResponse404Type1 | Error | GetPageDataFormattedResponse500Type1]
     """


    kwargs = _get_kwargs(
        id=id,
cursor_id=cursor_id,
page_id=page_id,
format_=format_,

    )

    response = await client.get_async_httpx_client().request(
        **kwargs
    )

    return _build_response(client=client, response=response)

async def asyncio(
    id: str,
    cursor_id: str,
    page_id: str,
    format_: str,
    *,
    client: AuthenticatedClient | Client,

) -> ContentResponse | Error | GetPageDataFormattedResponse401Type1 | Error | GetPageDataFormattedResponse404Type1 | Error | GetPageDataFormattedResponse500Type1 | None:
    """ Fetch Page data with format

     Fetch Page data with format

    Args:
        id (str):
        cursor_id (str):
        page_id (str):
        format_ (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        ContentResponse | Error | GetPageDataFormattedResponse401Type1 | Error | GetPageDataFormattedResponse404Type1 | Error | GetPageDataFormattedResponse500Type1
     """


    return (await asyncio_detailed(
        id=id,
cursor_id=cursor_id,
page_id=page_id,
format_=format_,
client=client,

    )).parsed
