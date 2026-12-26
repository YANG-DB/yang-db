from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.basic_cursor_request import BasicCursorRequest
from ...models.create_cursor_response_400_type_1 import CreateCursorResponse400Type1
from ...models.create_cursor_response_401_type_1 import CreateCursorResponse401Type1
from ...models.create_cursor_response_404_type_1 import CreateCursorResponse404Type1
from ...models.create_cursor_response_409_type_1 import CreateCursorResponse409Type1
from ...models.create_cursor_response_500_type_1 import CreateCursorResponse500Type1
from ...models.csv_cursor_request import CsvCursorRequest
from ...models.cursor_resource_info_response import CursorResourceInfoResponse
from ...models.error import Error
from ...models.find_paths_cursor_request import FindPathsCursorRequest
from ...models.graph_cursor_request import GraphCursorRequest
from ...models.graph_hierarchy_cursor_request import GraphHierarchyCursorRequest
from ...models.inner_cursor_request import InnerCursorRequest
from ...models.neighbourhood_cursor_request import NeighbourhoodCursorRequest
from ...models.projection_cursor_request import ProjectionCursorRequest
from ...models.subgraph_cursor_request import SubgraphCursorRequest
from typing import cast



def _get_kwargs(
    id: str,
    *,
    body: BasicCursorRequest | CsvCursorRequest | FindPathsCursorRequest | GraphCursorRequest | GraphHierarchyCursorRequest | InnerCursorRequest | NeighbourhoodCursorRequest | ProjectionCursorRequest | SubgraphCursorRequest,

) -> dict[str, Any]:
    headers: dict[str, Any] = {}


    

    

    _kwargs: dict[str, Any] = {
        "method": "post",
        "url": "/query/{id}/cursor".format(id=quote(str(id), safe=""),),
    }

    
    if isinstance(body, BasicCursorRequest):
        _kwargs["json"] = body.to_dict()
    elif isinstance(body, GraphCursorRequest):
        _kwargs["json"] = body.to_dict()
    elif isinstance(body, GraphHierarchyCursorRequest):
        _kwargs["json"] = body.to_dict()
    elif isinstance(body, SubgraphCursorRequest):
        _kwargs["json"] = body.to_dict()
    elif isinstance(body, NeighbourhoodCursorRequest):
        _kwargs["json"] = body.to_dict()
    elif isinstance(body, FindPathsCursorRequest):
        _kwargs["json"] = body.to_dict()
    elif isinstance(body, CsvCursorRequest):
        _kwargs["json"] = body.to_dict()
    elif isinstance(body, ProjectionCursorRequest):
        _kwargs["json"] = body.to_dict()
    else:
        _kwargs["json"] = body.to_dict()


    headers["Content-Type"] = "application/json"

    _kwargs["headers"] = headers
    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> CreateCursorResponse400Type1 | Error | CreateCursorResponse401Type1 | Error | CreateCursorResponse404Type1 | Error | CreateCursorResponse409Type1 | Error | CreateCursorResponse500Type1 | Error | CursorResourceInfoResponse | None:
    if response.status_code == 201:
        response_201 = CursorResourceInfoResponse.from_dict(response.json())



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


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[CreateCursorResponse400Type1 | Error | CreateCursorResponse401Type1 | Error | CreateCursorResponse404Type1 | Error | CreateCursorResponse409Type1 | Error | CreateCursorResponse500Type1 | Error | CursorResourceInfoResponse]:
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
    body: BasicCursorRequest | CsvCursorRequest | FindPathsCursorRequest | GraphCursorRequest | GraphHierarchyCursorRequest | InnerCursorRequest | NeighbourhoodCursorRequest | ProjectionCursorRequest | SubgraphCursorRequest,

) -> Response[CreateCursorResponse400Type1 | Error | CreateCursorResponse401Type1 | Error | CreateCursorResponse404Type1 | Error | CreateCursorResponse409Type1 | Error | CreateCursorResponse500Type1 | Error | CursorResourceInfoResponse]:
    """ Create cursor

     Create cursor for query Id. Read the cursor's id from the answer: it is not always a plain number.

    Args:
        id (str):
        body (BasicCursorRequest | CsvCursorRequest | FindPathsCursorRequest | GraphCursorRequest
            | GraphHierarchyCursorRequest | InnerCursorRequest | NeighbourhoodCursorRequest |
            ProjectionCursorRequest | SubgraphCursorRequest): A cursor request: `cursorType` picks the
            cursor and the fields it takes (CursorType lists them).

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[CreateCursorResponse400Type1 | Error | CreateCursorResponse401Type1 | Error | CreateCursorResponse404Type1 | Error | CreateCursorResponse409Type1 | Error | CreateCursorResponse500Type1 | Error | CursorResourceInfoResponse]
     """


    kwargs = _get_kwargs(
        id=id,
body=body,

    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)

def sync(
    id: str,
    *,
    client: AuthenticatedClient | Client,
    body: BasicCursorRequest | CsvCursorRequest | FindPathsCursorRequest | GraphCursorRequest | GraphHierarchyCursorRequest | InnerCursorRequest | NeighbourhoodCursorRequest | ProjectionCursorRequest | SubgraphCursorRequest,

) -> CreateCursorResponse400Type1 | Error | CreateCursorResponse401Type1 | Error | CreateCursorResponse404Type1 | Error | CreateCursorResponse409Type1 | Error | CreateCursorResponse500Type1 | Error | CursorResourceInfoResponse | None:
    """ Create cursor

     Create cursor for query Id. Read the cursor's id from the answer: it is not always a plain number.

    Args:
        id (str):
        body (BasicCursorRequest | CsvCursorRequest | FindPathsCursorRequest | GraphCursorRequest
            | GraphHierarchyCursorRequest | InnerCursorRequest | NeighbourhoodCursorRequest |
            ProjectionCursorRequest | SubgraphCursorRequest): A cursor request: `cursorType` picks the
            cursor and the fields it takes (CursorType lists them).

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        CreateCursorResponse400Type1 | Error | CreateCursorResponse401Type1 | Error | CreateCursorResponse404Type1 | Error | CreateCursorResponse409Type1 | Error | CreateCursorResponse500Type1 | Error | CursorResourceInfoResponse
     """


    return sync_detailed(
        id=id,
client=client,
body=body,

    ).parsed

async def asyncio_detailed(
    id: str,
    *,
    client: AuthenticatedClient | Client,
    body: BasicCursorRequest | CsvCursorRequest | FindPathsCursorRequest | GraphCursorRequest | GraphHierarchyCursorRequest | InnerCursorRequest | NeighbourhoodCursorRequest | ProjectionCursorRequest | SubgraphCursorRequest,

) -> Response[CreateCursorResponse400Type1 | Error | CreateCursorResponse401Type1 | Error | CreateCursorResponse404Type1 | Error | CreateCursorResponse409Type1 | Error | CreateCursorResponse500Type1 | Error | CursorResourceInfoResponse]:
    """ Create cursor

     Create cursor for query Id. Read the cursor's id from the answer: it is not always a plain number.

    Args:
        id (str):
        body (BasicCursorRequest | CsvCursorRequest | FindPathsCursorRequest | GraphCursorRequest
            | GraphHierarchyCursorRequest | InnerCursorRequest | NeighbourhoodCursorRequest |
            ProjectionCursorRequest | SubgraphCursorRequest): A cursor request: `cursorType` picks the
            cursor and the fields it takes (CursorType lists them).

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[CreateCursorResponse400Type1 | Error | CreateCursorResponse401Type1 | Error | CreateCursorResponse404Type1 | Error | CreateCursorResponse409Type1 | Error | CreateCursorResponse500Type1 | Error | CursorResourceInfoResponse]
     """


    kwargs = _get_kwargs(
        id=id,
body=body,

    )

    response = await client.get_async_httpx_client().request(
        **kwargs
    )

    return _build_response(client=client, response=response)

async def asyncio(
    id: str,
    *,
    client: AuthenticatedClient | Client,
    body: BasicCursorRequest | CsvCursorRequest | FindPathsCursorRequest | GraphCursorRequest | GraphHierarchyCursorRequest | InnerCursorRequest | NeighbourhoodCursorRequest | ProjectionCursorRequest | SubgraphCursorRequest,

) -> CreateCursorResponse400Type1 | Error | CreateCursorResponse401Type1 | Error | CreateCursorResponse404Type1 | Error | CreateCursorResponse409Type1 | Error | CreateCursorResponse500Type1 | Error | CursorResourceInfoResponse | None:
    """ Create cursor

     Create cursor for query Id. Read the cursor's id from the answer: it is not always a plain number.

    Args:
        id (str):
        body (BasicCursorRequest | CsvCursorRequest | FindPathsCursorRequest | GraphCursorRequest
            | GraphHierarchyCursorRequest | InnerCursorRequest | NeighbourhoodCursorRequest |
            ProjectionCursorRequest | SubgraphCursorRequest): A cursor request: `cursorType` picks the
            cursor and the fields it takes (CursorType lists them).

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        CreateCursorResponse400Type1 | Error | CreateCursorResponse401Type1 | Error | CreateCursorResponse404Type1 | Error | CreateCursorResponse409Type1 | Error | CreateCursorResponse500Type1 | Error | CursorResourceInfoResponse
     """


    return (await asyncio_detailed(
        id=id,
client=client,
body=body,

    )).parsed
