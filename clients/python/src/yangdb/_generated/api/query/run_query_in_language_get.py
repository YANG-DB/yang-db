from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.cursor_type import CursorType
from ...models.error import Error
from ...models.query_resource_info_response import QueryResourceInfoResponse
from ...models.run_query_in_language_get_response_400_type_1 import RunQueryInLanguageGetResponse400Type1
from ...models.run_query_in_language_get_response_401_type_1 import RunQueryInLanguageGetResponse401Type1
from ...models.run_query_in_language_get_response_404_type_1 import RunQueryInLanguageGetResponse404Type1
from ...models.run_query_in_language_get_response_422_type_1 import RunQueryInLanguageGetResponse422Type1
from ...models.run_query_in_language_get_response_500_type_1 import RunQueryInLanguageGetResponse500Type1
from ...types import UNSET, Unset
from typing import cast



def _get_kwargs(
    lang: str,
    *,
    query: str | Unset = UNSET,
    ontology: str,
    page_size: int | Unset = UNSET,
    cursor_type: CursorType | Unset = UNSET,
    profile: bool | Unset = False,

) -> dict[str, Any]:
    

    

    params: dict[str, Any] = {}

    params["query"] = query

    params["ontology"] = ontology

    params["pageSize"] = page_size

    json_cursor_type: str | Unset = UNSET
    if not isinstance(cursor_type, Unset):
        json_cursor_type = cursor_type.value

    params["cursorType"] = json_cursor_type

    params["profile"] = profile


    params = {k: v for k, v in params.items() if v is not UNSET and v is not None}


    _kwargs: dict[str, Any] = {
        "method": "get",
        "url": "/query/{lang}/run".format(lang=quote(str(lang), safe=""),),
        "params": params,
    }


    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Error | RunQueryInLanguageGetResponse400Type1 | Error | RunQueryInLanguageGetResponse401Type1 | Error | RunQueryInLanguageGetResponse404Type1 | Error | RunQueryInLanguageGetResponse422Type1 | Error | RunQueryInLanguageGetResponse500Type1 | QueryResourceInfoResponse | None:
    if response.status_code == 201:
        response_201 = QueryResourceInfoResponse.from_dict(response.json())



        return response_201

    if response.status_code == 400:
        def _parse_response_400(data: object) -> Error | RunQueryInLanguageGetResponse400Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_400_type_0 = Error.from_dict(data)



                return response_400_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_400_type_1 = RunQueryInLanguageGetResponse400Type1.from_dict(data)



            return response_400_type_1

        response_400 = _parse_response_400(response.json())

        return response_400

    if response.status_code == 401:
        def _parse_response_401(data: object) -> Error | RunQueryInLanguageGetResponse401Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = RunQueryInLanguageGetResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 404:
        def _parse_response_404(data: object) -> Error | RunQueryInLanguageGetResponse404Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_404_type_0 = Error.from_dict(data)



                return response_404_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_404_type_1 = RunQueryInLanguageGetResponse404Type1.from_dict(data)



            return response_404_type_1

        response_404 = _parse_response_404(response.json())

        return response_404

    if response.status_code == 422:
        def _parse_response_422(data: object) -> Error | RunQueryInLanguageGetResponse422Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_422_type_0 = Error.from_dict(data)



                return response_422_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_422_type_1 = RunQueryInLanguageGetResponse422Type1.from_dict(data)



            return response_422_type_1

        response_422 = _parse_response_422(response.json())

        return response_422

    if response.status_code == 500:
        def _parse_response_500(data: object) -> Error | RunQueryInLanguageGetResponse500Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = RunQueryInLanguageGetResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[Error | RunQueryInLanguageGetResponse400Type1 | Error | RunQueryInLanguageGetResponse401Type1 | Error | RunQueryInLanguageGetResponse404Type1 | Error | RunQueryInLanguageGetResponse422Type1 | Error | RunQueryInLanguageGetResponse500Type1 | QueryResourceInfoResponse]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    lang: str,
    *,
    client: AuthenticatedClient | Client,
    query: str | Unset = UNSET,
    ontology: str,
    page_size: int | Unset = UNSET,
    cursor_type: CursorType | Unset = UNSET,
    profile: bool | Unset = False,

) -> Response[Error | RunQueryInLanguageGetResponse400Type1 | Error | RunQueryInLanguageGetResponse401Type1 | Error | RunQueryInLanguageGetResponse404Type1 | Error | RunQueryInLanguageGetResponse422Type1 | Error | RunQueryInLanguageGetResponse500Type1 | QueryResourceInfoResponse]:
    """ Run a query in any registered language

     Any registered language: v1, cypher, graphQL, sparql; an unknown one answers 404 with the list. The
    query text is the `query` parameter or the request body.

    Args:
        lang (str):
        query (str | Unset):
        ontology (str):
        page_size (int | Unset):
        cursor_type (CursorType | Unset): The cursor types the engine knows. `forwardPaths` (the
            default of the `/run` routes), `paths`: the query's paths; `count`: counts;
            `hierarchyFlatten`, `graphHierarchy`, `LogicalGraphCursorRequest`: graph shapes; `graph`:
            the matched nodes and edges; `subgraph`: the matched subgraph, optionally ranked;
            `neighbourhood`: search inside the nodes a pattern variable reached (needs `tag`);
            `findPaths`: shortest paths; `csv`: rows; `projection`: rows saved to the projection
            index; `inner`: used by the engine for a query with inner queries. With the GraphQL
            extension a cursor request body may also say `graphQL`.
        profile (bool | Unset):  Default: False.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Error | RunQueryInLanguageGetResponse400Type1 | Error | RunQueryInLanguageGetResponse401Type1 | Error | RunQueryInLanguageGetResponse404Type1 | Error | RunQueryInLanguageGetResponse422Type1 | Error | RunQueryInLanguageGetResponse500Type1 | QueryResourceInfoResponse]
     """


    kwargs = _get_kwargs(
        lang=lang,
query=query,
ontology=ontology,
page_size=page_size,
cursor_type=cursor_type,
profile=profile,

    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)

def sync(
    lang: str,
    *,
    client: AuthenticatedClient | Client,
    query: str | Unset = UNSET,
    ontology: str,
    page_size: int | Unset = UNSET,
    cursor_type: CursorType | Unset = UNSET,
    profile: bool | Unset = False,

) -> Error | RunQueryInLanguageGetResponse400Type1 | Error | RunQueryInLanguageGetResponse401Type1 | Error | RunQueryInLanguageGetResponse404Type1 | Error | RunQueryInLanguageGetResponse422Type1 | Error | RunQueryInLanguageGetResponse500Type1 | QueryResourceInfoResponse | None:
    """ Run a query in any registered language

     Any registered language: v1, cypher, graphQL, sparql; an unknown one answers 404 with the list. The
    query text is the `query` parameter or the request body.

    Args:
        lang (str):
        query (str | Unset):
        ontology (str):
        page_size (int | Unset):
        cursor_type (CursorType | Unset): The cursor types the engine knows. `forwardPaths` (the
            default of the `/run` routes), `paths`: the query's paths; `count`: counts;
            `hierarchyFlatten`, `graphHierarchy`, `LogicalGraphCursorRequest`: graph shapes; `graph`:
            the matched nodes and edges; `subgraph`: the matched subgraph, optionally ranked;
            `neighbourhood`: search inside the nodes a pattern variable reached (needs `tag`);
            `findPaths`: shortest paths; `csv`: rows; `projection`: rows saved to the projection
            index; `inner`: used by the engine for a query with inner queries. With the GraphQL
            extension a cursor request body may also say `graphQL`.
        profile (bool | Unset):  Default: False.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Error | RunQueryInLanguageGetResponse400Type1 | Error | RunQueryInLanguageGetResponse401Type1 | Error | RunQueryInLanguageGetResponse404Type1 | Error | RunQueryInLanguageGetResponse422Type1 | Error | RunQueryInLanguageGetResponse500Type1 | QueryResourceInfoResponse
     """


    return sync_detailed(
        lang=lang,
client=client,
query=query,
ontology=ontology,
page_size=page_size,
cursor_type=cursor_type,
profile=profile,

    ).parsed

async def asyncio_detailed(
    lang: str,
    *,
    client: AuthenticatedClient | Client,
    query: str | Unset = UNSET,
    ontology: str,
    page_size: int | Unset = UNSET,
    cursor_type: CursorType | Unset = UNSET,
    profile: bool | Unset = False,

) -> Response[Error | RunQueryInLanguageGetResponse400Type1 | Error | RunQueryInLanguageGetResponse401Type1 | Error | RunQueryInLanguageGetResponse404Type1 | Error | RunQueryInLanguageGetResponse422Type1 | Error | RunQueryInLanguageGetResponse500Type1 | QueryResourceInfoResponse]:
    """ Run a query in any registered language

     Any registered language: v1, cypher, graphQL, sparql; an unknown one answers 404 with the list. The
    query text is the `query` parameter or the request body.

    Args:
        lang (str):
        query (str | Unset):
        ontology (str):
        page_size (int | Unset):
        cursor_type (CursorType | Unset): The cursor types the engine knows. `forwardPaths` (the
            default of the `/run` routes), `paths`: the query's paths; `count`: counts;
            `hierarchyFlatten`, `graphHierarchy`, `LogicalGraphCursorRequest`: graph shapes; `graph`:
            the matched nodes and edges; `subgraph`: the matched subgraph, optionally ranked;
            `neighbourhood`: search inside the nodes a pattern variable reached (needs `tag`);
            `findPaths`: shortest paths; `csv`: rows; `projection`: rows saved to the projection
            index; `inner`: used by the engine for a query with inner queries. With the GraphQL
            extension a cursor request body may also say `graphQL`.
        profile (bool | Unset):  Default: False.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Error | RunQueryInLanguageGetResponse400Type1 | Error | RunQueryInLanguageGetResponse401Type1 | Error | RunQueryInLanguageGetResponse404Type1 | Error | RunQueryInLanguageGetResponse422Type1 | Error | RunQueryInLanguageGetResponse500Type1 | QueryResourceInfoResponse]
     """


    kwargs = _get_kwargs(
        lang=lang,
query=query,
ontology=ontology,
page_size=page_size,
cursor_type=cursor_type,
profile=profile,

    )

    response = await client.get_async_httpx_client().request(
        **kwargs
    )

    return _build_response(client=client, response=response)

async def asyncio(
    lang: str,
    *,
    client: AuthenticatedClient | Client,
    query: str | Unset = UNSET,
    ontology: str,
    page_size: int | Unset = UNSET,
    cursor_type: CursorType | Unset = UNSET,
    profile: bool | Unset = False,

) -> Error | RunQueryInLanguageGetResponse400Type1 | Error | RunQueryInLanguageGetResponse401Type1 | Error | RunQueryInLanguageGetResponse404Type1 | Error | RunQueryInLanguageGetResponse422Type1 | Error | RunQueryInLanguageGetResponse500Type1 | QueryResourceInfoResponse | None:
    """ Run a query in any registered language

     Any registered language: v1, cypher, graphQL, sparql; an unknown one answers 404 with the list. The
    query text is the `query` parameter or the request body.

    Args:
        lang (str):
        query (str | Unset):
        ontology (str):
        page_size (int | Unset):
        cursor_type (CursorType | Unset): The cursor types the engine knows. `forwardPaths` (the
            default of the `/run` routes), `paths`: the query's paths; `count`: counts;
            `hierarchyFlatten`, `graphHierarchy`, `LogicalGraphCursorRequest`: graph shapes; `graph`:
            the matched nodes and edges; `subgraph`: the matched subgraph, optionally ranked;
            `neighbourhood`: search inside the nodes a pattern variable reached (needs `tag`);
            `findPaths`: shortest paths; `csv`: rows; `projection`: rows saved to the projection
            index; `inner`: used by the engine for a query with inner queries. With the GraphQL
            extension a cursor request body may also say `graphQL`.
        profile (bool | Unset):  Default: False.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Error | RunQueryInLanguageGetResponse400Type1 | Error | RunQueryInLanguageGetResponse401Type1 | Error | RunQueryInLanguageGetResponse404Type1 | Error | RunQueryInLanguageGetResponse422Type1 | Error | RunQueryInLanguageGetResponse500Type1 | QueryResourceInfoResponse
     """


    return (await asyncio_detailed(
        lang=lang,
client=client,
query=query,
ontology=ontology,
page_size=page_size,
cursor_type=cursor_type,
profile=profile,

    )).parsed
