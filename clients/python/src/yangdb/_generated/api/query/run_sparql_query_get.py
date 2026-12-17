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
from ...models.run_sparql_query_get_response_400_type_1 import RunSparqlQueryGetResponse400Type1
from ...models.run_sparql_query_get_response_401_type_1 import RunSparqlQueryGetResponse401Type1
from ...models.run_sparql_query_get_response_422_type_1 import RunSparqlQueryGetResponse422Type1
from ...models.run_sparql_query_get_response_500_type_1 import RunSparqlQueryGetResponse500Type1
from ...types import UNSET, Unset
from typing import cast



def _get_kwargs(
    *,
    page_size: int | Unset = UNSET,
    cursor_type: CursorType | Unset = UNSET,
    sparql: str = '\\"PREFIX foaf:  <http://xmlns.com/foaf/0.1/>\\\\n\\" +\n \\"SELECT ?name\\\\n\\" +\n \\"WHERE {\\\\n\\" +\n \\"    ?person foaf:firstName ?name .\\\\n\\" +\n \\"    ?person rdf:type foaf:Person .\\\\n\\" +\n \\"}\\"',
    ontology: str,
    profile: bool | Unset = False,

) -> dict[str, Any]:
    

    

    params: dict[str, Any] = {}

    params["pageSize"] = page_size

    json_cursor_type: str | Unset = UNSET
    if not isinstance(cursor_type, Unset):
        json_cursor_type = cursor_type.value

    params["cursorType"] = json_cursor_type

    params["sparql"] = sparql

    params["ontology"] = ontology

    params["profile"] = profile


    params = {k: v for k, v in params.items() if v is not UNSET and v is not None}


    _kwargs: dict[str, Any] = {
        "method": "get",
        "url": "/query/sparql/run",
        "params": params,
    }


    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Error | RunSparqlQueryGetResponse400Type1 | Error | RunSparqlQueryGetResponse401Type1 | Error | RunSparqlQueryGetResponse422Type1 | Error | RunSparqlQueryGetResponse500Type1 | QueryResourceInfoResponse | None:
    if response.status_code == 201:
        response_201 = QueryResourceInfoResponse.from_dict(response.json())



        return response_201

    if response.status_code == 400:
        def _parse_response_400(data: object) -> Error | RunSparqlQueryGetResponse400Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_400_type_0 = Error.from_dict(data)



                return response_400_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_400_type_1 = RunSparqlQueryGetResponse400Type1.from_dict(data)



            return response_400_type_1

        response_400 = _parse_response_400(response.json())

        return response_400

    if response.status_code == 401:
        def _parse_response_401(data: object) -> Error | RunSparqlQueryGetResponse401Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = RunSparqlQueryGetResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 422:
        def _parse_response_422(data: object) -> Error | RunSparqlQueryGetResponse422Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_422_type_0 = Error.from_dict(data)



                return response_422_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_422_type_1 = RunSparqlQueryGetResponse422Type1.from_dict(data)



            return response_422_type_1

        response_422 = _parse_response_422(response.json())

        return response_422

    if response.status_code == 500:
        def _parse_response_500(data: object) -> Error | RunSparqlQueryGetResponse500Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = RunSparqlQueryGetResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[Error | RunSparqlQueryGetResponse400Type1 | Error | RunSparqlQueryGetResponse401Type1 | Error | RunSparqlQueryGetResponse422Type1 | Error | RunSparqlQueryGetResponse500Type1 | QueryResourceInfoResponse]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    *,
    client: AuthenticatedClient | Client,
    page_size: int | Unset = UNSET,
    cursor_type: CursorType | Unset = UNSET,
    sparql: str = '\\"PREFIX foaf:  <http://xmlns.com/foaf/0.1/>\\\\n\\" +\n \\"SELECT ?name\\\\n\\" +\n \\"WHERE {\\\\n\\" +\n \\"    ?person foaf:firstName ?name .\\\\n\\" +\n \\"    ?person rdf:type foaf:Person .\\\\n\\" +\n \\"}\\"',
    ontology: str,
    profile: bool | Unset = False,

) -> Response[Error | RunSparqlQueryGetResponse400Type1 | Error | RunSparqlQueryGetResponse401Type1 | Error | RunSparqlQueryGetResponse422Type1 | Error | RunSparqlQueryGetResponse500Type1 | QueryResourceInfoResponse]:
    """ submit & run sparql query directly

     submit & run a sparql query to the engine

    Args:
        page_size (int | Unset):
        cursor_type (CursorType | Unset): The cursor types the engine knows. `forwardPaths` (the
            default of the `/run` routes), `paths`: the query's paths; `count`: counts;
            `hierarchyFlatten`, `graphHierarchy`, `LogicalGraphCursorRequest`: graph shapes; `graph`:
            the matched nodes and edges; `subgraph`: the matched subgraph, optionally ranked;
            `neighbourhood`: search inside the nodes a pattern variable reached (needs `tag`);
            `findPaths`: shortest paths; `csv`: rows; `projection`: rows saved to the projection
            index; `inner`: used by the engine for a query with inner queries. With the GraphQL
            extension a cursor request body may also say `graphQL`.
        sparql (str):  Default: '\\\\"PREFIX foaf:  <http://xmlns.com/foaf/0.1/>\\\\\\\\n\\\\"
            +\\n \\\\"SELECT ?name\\\\\\\\n\\\\" +\\n \\\\"WHERE {\\\\\\\\n\\\\" +\\n \\\\"    ?person
            foaf:firstName ?name .\\\\\\\\n\\\\" +\\n \\\\"    ?person rdf:type foaf:Person
            .\\\\\\\\n\\\\" +\\n \\\\"}\\\\"'.
        ontology (str):
        profile (bool | Unset):  Default: False.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Error | RunSparqlQueryGetResponse400Type1 | Error | RunSparqlQueryGetResponse401Type1 | Error | RunSparqlQueryGetResponse422Type1 | Error | RunSparqlQueryGetResponse500Type1 | QueryResourceInfoResponse]
     """


    kwargs = _get_kwargs(
        page_size=page_size,
cursor_type=cursor_type,
sparql=sparql,
ontology=ontology,
profile=profile,

    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)

def sync(
    *,
    client: AuthenticatedClient | Client,
    page_size: int | Unset = UNSET,
    cursor_type: CursorType | Unset = UNSET,
    sparql: str = '\\"PREFIX foaf:  <http://xmlns.com/foaf/0.1/>\\\\n\\" +\n \\"SELECT ?name\\\\n\\" +\n \\"WHERE {\\\\n\\" +\n \\"    ?person foaf:firstName ?name .\\\\n\\" +\n \\"    ?person rdf:type foaf:Person .\\\\n\\" +\n \\"}\\"',
    ontology: str,
    profile: bool | Unset = False,

) -> Error | RunSparqlQueryGetResponse400Type1 | Error | RunSparqlQueryGetResponse401Type1 | Error | RunSparqlQueryGetResponse422Type1 | Error | RunSparqlQueryGetResponse500Type1 | QueryResourceInfoResponse | None:
    """ submit & run sparql query directly

     submit & run a sparql query to the engine

    Args:
        page_size (int | Unset):
        cursor_type (CursorType | Unset): The cursor types the engine knows. `forwardPaths` (the
            default of the `/run` routes), `paths`: the query's paths; `count`: counts;
            `hierarchyFlatten`, `graphHierarchy`, `LogicalGraphCursorRequest`: graph shapes; `graph`:
            the matched nodes and edges; `subgraph`: the matched subgraph, optionally ranked;
            `neighbourhood`: search inside the nodes a pattern variable reached (needs `tag`);
            `findPaths`: shortest paths; `csv`: rows; `projection`: rows saved to the projection
            index; `inner`: used by the engine for a query with inner queries. With the GraphQL
            extension a cursor request body may also say `graphQL`.
        sparql (str):  Default: '\\\\"PREFIX foaf:  <http://xmlns.com/foaf/0.1/>\\\\\\\\n\\\\"
            +\\n \\\\"SELECT ?name\\\\\\\\n\\\\" +\\n \\\\"WHERE {\\\\\\\\n\\\\" +\\n \\\\"    ?person
            foaf:firstName ?name .\\\\\\\\n\\\\" +\\n \\\\"    ?person rdf:type foaf:Person
            .\\\\\\\\n\\\\" +\\n \\\\"}\\\\"'.
        ontology (str):
        profile (bool | Unset):  Default: False.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Error | RunSparqlQueryGetResponse400Type1 | Error | RunSparqlQueryGetResponse401Type1 | Error | RunSparqlQueryGetResponse422Type1 | Error | RunSparqlQueryGetResponse500Type1 | QueryResourceInfoResponse
     """


    return sync_detailed(
        client=client,
page_size=page_size,
cursor_type=cursor_type,
sparql=sparql,
ontology=ontology,
profile=profile,

    ).parsed

async def asyncio_detailed(
    *,
    client: AuthenticatedClient | Client,
    page_size: int | Unset = UNSET,
    cursor_type: CursorType | Unset = UNSET,
    sparql: str = '\\"PREFIX foaf:  <http://xmlns.com/foaf/0.1/>\\\\n\\" +\n \\"SELECT ?name\\\\n\\" +\n \\"WHERE {\\\\n\\" +\n \\"    ?person foaf:firstName ?name .\\\\n\\" +\n \\"    ?person rdf:type foaf:Person .\\\\n\\" +\n \\"}\\"',
    ontology: str,
    profile: bool | Unset = False,

) -> Response[Error | RunSparqlQueryGetResponse400Type1 | Error | RunSparqlQueryGetResponse401Type1 | Error | RunSparqlQueryGetResponse422Type1 | Error | RunSparqlQueryGetResponse500Type1 | QueryResourceInfoResponse]:
    """ submit & run sparql query directly

     submit & run a sparql query to the engine

    Args:
        page_size (int | Unset):
        cursor_type (CursorType | Unset): The cursor types the engine knows. `forwardPaths` (the
            default of the `/run` routes), `paths`: the query's paths; `count`: counts;
            `hierarchyFlatten`, `graphHierarchy`, `LogicalGraphCursorRequest`: graph shapes; `graph`:
            the matched nodes and edges; `subgraph`: the matched subgraph, optionally ranked;
            `neighbourhood`: search inside the nodes a pattern variable reached (needs `tag`);
            `findPaths`: shortest paths; `csv`: rows; `projection`: rows saved to the projection
            index; `inner`: used by the engine for a query with inner queries. With the GraphQL
            extension a cursor request body may also say `graphQL`.
        sparql (str):  Default: '\\\\"PREFIX foaf:  <http://xmlns.com/foaf/0.1/>\\\\\\\\n\\\\"
            +\\n \\\\"SELECT ?name\\\\\\\\n\\\\" +\\n \\\\"WHERE {\\\\\\\\n\\\\" +\\n \\\\"    ?person
            foaf:firstName ?name .\\\\\\\\n\\\\" +\\n \\\\"    ?person rdf:type foaf:Person
            .\\\\\\\\n\\\\" +\\n \\\\"}\\\\"'.
        ontology (str):
        profile (bool | Unset):  Default: False.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Error | RunSparqlQueryGetResponse400Type1 | Error | RunSparqlQueryGetResponse401Type1 | Error | RunSparqlQueryGetResponse422Type1 | Error | RunSparqlQueryGetResponse500Type1 | QueryResourceInfoResponse]
     """


    kwargs = _get_kwargs(
        page_size=page_size,
cursor_type=cursor_type,
sparql=sparql,
ontology=ontology,
profile=profile,

    )

    response = await client.get_async_httpx_client().request(
        **kwargs
    )

    return _build_response(client=client, response=response)

async def asyncio(
    *,
    client: AuthenticatedClient | Client,
    page_size: int | Unset = UNSET,
    cursor_type: CursorType | Unset = UNSET,
    sparql: str = '\\"PREFIX foaf:  <http://xmlns.com/foaf/0.1/>\\\\n\\" +\n \\"SELECT ?name\\\\n\\" +\n \\"WHERE {\\\\n\\" +\n \\"    ?person foaf:firstName ?name .\\\\n\\" +\n \\"    ?person rdf:type foaf:Person .\\\\n\\" +\n \\"}\\"',
    ontology: str,
    profile: bool | Unset = False,

) -> Error | RunSparqlQueryGetResponse400Type1 | Error | RunSparqlQueryGetResponse401Type1 | Error | RunSparqlQueryGetResponse422Type1 | Error | RunSparqlQueryGetResponse500Type1 | QueryResourceInfoResponse | None:
    """ submit & run sparql query directly

     submit & run a sparql query to the engine

    Args:
        page_size (int | Unset):
        cursor_type (CursorType | Unset): The cursor types the engine knows. `forwardPaths` (the
            default of the `/run` routes), `paths`: the query's paths; `count`: counts;
            `hierarchyFlatten`, `graphHierarchy`, `LogicalGraphCursorRequest`: graph shapes; `graph`:
            the matched nodes and edges; `subgraph`: the matched subgraph, optionally ranked;
            `neighbourhood`: search inside the nodes a pattern variable reached (needs `tag`);
            `findPaths`: shortest paths; `csv`: rows; `projection`: rows saved to the projection
            index; `inner`: used by the engine for a query with inner queries. With the GraphQL
            extension a cursor request body may also say `graphQL`.
        sparql (str):  Default: '\\\\"PREFIX foaf:  <http://xmlns.com/foaf/0.1/>\\\\\\\\n\\\\"
            +\\n \\\\"SELECT ?name\\\\\\\\n\\\\" +\\n \\\\"WHERE {\\\\\\\\n\\\\" +\\n \\\\"    ?person
            foaf:firstName ?name .\\\\\\\\n\\\\" +\\n \\\\"    ?person rdf:type foaf:Person
            .\\\\\\\\n\\\\" +\\n \\\\"}\\\\"'.
        ontology (str):
        profile (bool | Unset):  Default: False.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Error | RunSparqlQueryGetResponse400Type1 | Error | RunSparqlQueryGetResponse401Type1 | Error | RunSparqlQueryGetResponse422Type1 | Error | RunSparqlQueryGetResponse500Type1 | QueryResourceInfoResponse
     """


    return (await asyncio_detailed(
        client=client,
page_size=page_size,
cursor_type=cursor_type,
sparql=sparql,
ontology=ontology,
profile=profile,

    )).parsed
