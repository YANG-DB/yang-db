from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.boolean_response import BooleanResponse
from ...models.delete_page_response_401_type_1 import DeletePageResponse401Type1
from ...models.delete_page_response_403_type_1 import DeletePageResponse403Type1
from ...models.delete_page_response_404_type_1 import DeletePageResponse404Type1
from ...models.delete_page_response_500_type_1 import DeletePageResponse500Type1
from ...models.error import Error
from typing import cast



def _get_kwargs(
    id: str,
    cursor_id: str,
    page_id: str,

) -> dict[str, Any]:
    

    

    

    _kwargs: dict[str, Any] = {
        "method": "delete",
        "url": "/query/{id}/cursor/{cursor_id}/page/{page_id}".format(id=quote(str(id), safe=""),cursor_id=quote(str(cursor_id), safe=""),page_id=quote(str(page_id), safe=""),),
    }


    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> BooleanResponse | DeletePageResponse401Type1 | Error | DeletePageResponse403Type1 | Error | DeletePageResponse404Type1 | Error | DeletePageResponse500Type1 | Error | None:
    if response.status_code == 202:
        response_202 = BooleanResponse.from_dict(response.json())



        return response_202

    if response.status_code == 401:
        def _parse_response_401(data: object) -> DeletePageResponse401Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = DeletePageResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 403:
        def _parse_response_403(data: object) -> DeletePageResponse403Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_403_type_0 = Error.from_dict(data)



                return response_403_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_403_type_1 = DeletePageResponse403Type1.from_dict(data)



            return response_403_type_1

        response_403 = _parse_response_403(response.json())

        return response_403

    if response.status_code == 404:
        def _parse_response_404(data: object) -> DeletePageResponse404Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_404_type_0 = Error.from_dict(data)



                return response_404_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_404_type_1 = DeletePageResponse404Type1.from_dict(data)



            return response_404_type_1

        response_404 = _parse_response_404(response.json())

        return response_404

    if response.status_code == 500:
        def _parse_response_500(data: object) -> DeletePageResponse500Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = DeletePageResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[BooleanResponse | DeletePageResponse401Type1 | Error | DeletePageResponse403Type1 | Error | DeletePageResponse404Type1 | Error | DeletePageResponse500Type1 | Error]:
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
    *,
    client: AuthenticatedClient | Client,

) -> Response[BooleanResponse | DeletePageResponse401Type1 | Error | DeletePageResponse403Type1 | Error | DeletePageResponse404Type1 | Error | DeletePageResponse500Type1 | Error]:
    """ Deletes a page by ID

     Deletes a page by ID. Needs the `admin` role: a `read` key gets 403 (0.18.0). An unknown id is 404.

    Args:
        id (str):
        cursor_id (str):
        page_id (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[BooleanResponse | DeletePageResponse401Type1 | Error | DeletePageResponse403Type1 | Error | DeletePageResponse404Type1 | Error | DeletePageResponse500Type1 | Error]
     """


    kwargs = _get_kwargs(
        id=id,
cursor_id=cursor_id,
page_id=page_id,

    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)

def sync(
    id: str,
    cursor_id: str,
    page_id: str,
    *,
    client: AuthenticatedClient | Client,

) -> BooleanResponse | DeletePageResponse401Type1 | Error | DeletePageResponse403Type1 | Error | DeletePageResponse404Type1 | Error | DeletePageResponse500Type1 | Error | None:
    """ Deletes a page by ID

     Deletes a page by ID. Needs the `admin` role: a `read` key gets 403 (0.18.0). An unknown id is 404.

    Args:
        id (str):
        cursor_id (str):
        page_id (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        BooleanResponse | DeletePageResponse401Type1 | Error | DeletePageResponse403Type1 | Error | DeletePageResponse404Type1 | Error | DeletePageResponse500Type1 | Error
     """


    return sync_detailed(
        id=id,
cursor_id=cursor_id,
page_id=page_id,
client=client,

    ).parsed

async def asyncio_detailed(
    id: str,
    cursor_id: str,
    page_id: str,
    *,
    client: AuthenticatedClient | Client,

) -> Response[BooleanResponse | DeletePageResponse401Type1 | Error | DeletePageResponse403Type1 | Error | DeletePageResponse404Type1 | Error | DeletePageResponse500Type1 | Error]:
    """ Deletes a page by ID

     Deletes a page by ID. Needs the `admin` role: a `read` key gets 403 (0.18.0). An unknown id is 404.

    Args:
        id (str):
        cursor_id (str):
        page_id (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[BooleanResponse | DeletePageResponse401Type1 | Error | DeletePageResponse403Type1 | Error | DeletePageResponse404Type1 | Error | DeletePageResponse500Type1 | Error]
     """


    kwargs = _get_kwargs(
        id=id,
cursor_id=cursor_id,
page_id=page_id,

    )

    response = await client.get_async_httpx_client().request(
        **kwargs
    )

    return _build_response(client=client, response=response)

async def asyncio(
    id: str,
    cursor_id: str,
    page_id: str,
    *,
    client: AuthenticatedClient | Client,

) -> BooleanResponse | DeletePageResponse401Type1 | Error | DeletePageResponse403Type1 | Error | DeletePageResponse404Type1 | Error | DeletePageResponse500Type1 | Error | None:
    """ Deletes a page by ID

     Deletes a page by ID. Needs the `admin` role: a `read` key gets 403 (0.18.0). An unknown id is 404.

    Args:
        id (str):
        cursor_id (str):
        page_id (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        BooleanResponse | DeletePageResponse401Type1 | Error | DeletePageResponse403Type1 | Error | DeletePageResponse404Type1 | Error | DeletePageResponse500Type1 | Error
     """


    return (await asyncio_detailed(
        id=id,
cursor_id=cursor_id,
page_id=page_id,
client=client,

    )).parsed
