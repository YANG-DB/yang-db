from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.error import Error
from ...models.get_projection_response_400_type_1 import GetProjectionResponse400Type1
from ...models.get_projection_response_401_type_1 import GetProjectionResponse401Type1
from ...models.get_projection_response_404_type_1 import GetProjectionResponse404Type1
from ...models.get_projection_response_500_type_1 import GetProjectionResponse500Type1
from ...types import UNSET, Unset
from typing import cast



def _get_kwargs(
    query_id: str,
    *,
    page_size: int | Unset = UNSET,
    after: int | Unset = UNSET,
    page: int | Unset = UNSET,

) -> dict[str, Any]:
    

    

    params: dict[str, Any] = {}

    params["pageSize"] = page_size

    params["after"] = after

    params["page"] = page


    params = {k: v for k, v in params.items() if v is not UNSET and v is not None}


    _kwargs: dict[str, Any] = {
        "method": "get",
        "url": "/query/{query_id}/projection".format(query_id=quote(str(query_id), safe=""),),
        "params": params,
    }


    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Any | Error | GetProjectionResponse400Type1 | Error | GetProjectionResponse401Type1 | Error | GetProjectionResponse404Type1 | Error | GetProjectionResponse500Type1 | None:
    if response.status_code == 200:
        response_200 = cast(Any, None)
        return response_200

    if response.status_code == 400:
        def _parse_response_400(data: object) -> Error | GetProjectionResponse400Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_400_type_0 = Error.from_dict(data)



                return response_400_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_400_type_1 = GetProjectionResponse400Type1.from_dict(data)



            return response_400_type_1

        response_400 = _parse_response_400(response.json())

        return response_400

    if response.status_code == 401:
        def _parse_response_401(data: object) -> Error | GetProjectionResponse401Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = GetProjectionResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 404:
        def _parse_response_404(data: object) -> Error | GetProjectionResponse404Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_404_type_0 = Error.from_dict(data)



                return response_404_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_404_type_1 = GetProjectionResponse404Type1.from_dict(data)



            return response_404_type_1

        response_404 = _parse_response_404(response.json())

        return response_404

    if response.status_code == 500:
        def _parse_response_500(data: object) -> Error | GetProjectionResponse500Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = GetProjectionResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[Any | Error | GetProjectionResponse400Type1 | Error | GetProjectionResponse401Type1 | Error | GetProjectionResponse404Type1 | Error | GetProjectionResponse500Type1]:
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
    page_size: int | Unset = UNSET,
    after: int | Unset = UNSET,
    page: int | Unset = UNSET,

) -> Response[Any | Error | GetProjectionResponse400Type1 | Error | GetProjectionResponse401Type1 | Error | GetProjectionResponse404Type1 | Error | GetProjectionResponse500Type1]:
    """ Read back a query's saved (projected) results

     Returns the rows a query saved with `cursorType=projection`, in result order, from the `projection`
    index. Rows are numbered from 0 (`rowId`). Paging uses `search_after` on the row number, so it needs
    no server-side state, costs the same at any depth and works after the query itself has expired. Pass
    the previous page's `next` as `after` to read on, or `page` to jump to a page. The response holds
    `total` (rows saved), `returned`, `next` (absent after the last row) and `results` (the rows, as in
    a cursor page).

    Args:
        query_id (str):
        page_size (int | Unset):
        after (int | Unset):
        page (int | Unset):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Any | Error | GetProjectionResponse400Type1 | Error | GetProjectionResponse401Type1 | Error | GetProjectionResponse404Type1 | Error | GetProjectionResponse500Type1]
     """


    kwargs = _get_kwargs(
        query_id=query_id,
page_size=page_size,
after=after,
page=page,

    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)

def sync(
    query_id: str,
    *,
    client: AuthenticatedClient | Client,
    page_size: int | Unset = UNSET,
    after: int | Unset = UNSET,
    page: int | Unset = UNSET,

) -> Any | Error | GetProjectionResponse400Type1 | Error | GetProjectionResponse401Type1 | Error | GetProjectionResponse404Type1 | Error | GetProjectionResponse500Type1 | None:
    """ Read back a query's saved (projected) results

     Returns the rows a query saved with `cursorType=projection`, in result order, from the `projection`
    index. Rows are numbered from 0 (`rowId`). Paging uses `search_after` on the row number, so it needs
    no server-side state, costs the same at any depth and works after the query itself has expired. Pass
    the previous page's `next` as `after` to read on, or `page` to jump to a page. The response holds
    `total` (rows saved), `returned`, `next` (absent after the last row) and `results` (the rows, as in
    a cursor page).

    Args:
        query_id (str):
        page_size (int | Unset):
        after (int | Unset):
        page (int | Unset):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Any | Error | GetProjectionResponse400Type1 | Error | GetProjectionResponse401Type1 | Error | GetProjectionResponse404Type1 | Error | GetProjectionResponse500Type1
     """


    return sync_detailed(
        query_id=query_id,
client=client,
page_size=page_size,
after=after,
page=page,

    ).parsed

async def asyncio_detailed(
    query_id: str,
    *,
    client: AuthenticatedClient | Client,
    page_size: int | Unset = UNSET,
    after: int | Unset = UNSET,
    page: int | Unset = UNSET,

) -> Response[Any | Error | GetProjectionResponse400Type1 | Error | GetProjectionResponse401Type1 | Error | GetProjectionResponse404Type1 | Error | GetProjectionResponse500Type1]:
    """ Read back a query's saved (projected) results

     Returns the rows a query saved with `cursorType=projection`, in result order, from the `projection`
    index. Rows are numbered from 0 (`rowId`). Paging uses `search_after` on the row number, so it needs
    no server-side state, costs the same at any depth and works after the query itself has expired. Pass
    the previous page's `next` as `after` to read on, or `page` to jump to a page. The response holds
    `total` (rows saved), `returned`, `next` (absent after the last row) and `results` (the rows, as in
    a cursor page).

    Args:
        query_id (str):
        page_size (int | Unset):
        after (int | Unset):
        page (int | Unset):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Any | Error | GetProjectionResponse400Type1 | Error | GetProjectionResponse401Type1 | Error | GetProjectionResponse404Type1 | Error | GetProjectionResponse500Type1]
     """


    kwargs = _get_kwargs(
        query_id=query_id,
page_size=page_size,
after=after,
page=page,

    )

    response = await client.get_async_httpx_client().request(
        **kwargs
    )

    return _build_response(client=client, response=response)

async def asyncio(
    query_id: str,
    *,
    client: AuthenticatedClient | Client,
    page_size: int | Unset = UNSET,
    after: int | Unset = UNSET,
    page: int | Unset = UNSET,

) -> Any | Error | GetProjectionResponse400Type1 | Error | GetProjectionResponse401Type1 | Error | GetProjectionResponse404Type1 | Error | GetProjectionResponse500Type1 | None:
    """ Read back a query's saved (projected) results

     Returns the rows a query saved with `cursorType=projection`, in result order, from the `projection`
    index. Rows are numbered from 0 (`rowId`). Paging uses `search_after` on the row number, so it needs
    no server-side state, costs the same at any depth and works after the query itself has expired. Pass
    the previous page's `next` as `after` to read on, or `page` to jump to a page. The response holds
    `total` (rows saved), `returned`, `next` (absent after the last row) and `results` (the rows, as in
    a cursor page).

    Args:
        query_id (str):
        page_size (int | Unset):
        after (int | Unset):
        page (int | Unset):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Any | Error | GetProjectionResponse400Type1 | Error | GetProjectionResponse401Type1 | Error | GetProjectionResponse404Type1 | Error | GetProjectionResponse500Type1
     """


    return (await asyncio_detailed(
        query_id=query_id,
client=client,
page_size=page_size,
after=after,
page=page,

    )).parsed
