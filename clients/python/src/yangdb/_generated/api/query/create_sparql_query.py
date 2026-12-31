from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.create_sparql_query_response_400_type_1 import CreateSparqlQueryResponse400Type1
from ...models.create_sparql_query_response_401_type_1 import CreateSparqlQueryResponse401Type1
from ...models.create_sparql_query_response_409_type_1 import CreateSparqlQueryResponse409Type1
from ...models.create_sparql_query_response_422_type_1 import CreateSparqlQueryResponse422Type1
from ...models.create_sparql_query_response_500_type_1 import CreateSparqlQueryResponse500Type1
from ...models.error import Error
from ...models.query_resource_info_response import QueryResourceInfoResponse
from ...models.sparql_query_request import SparqlQueryRequest
from typing import cast



def _get_kwargs(
    *,
    body: SparqlQueryRequest,

) -> dict[str, Any]:
    headers: dict[str, Any] = {}


    

    

    _kwargs: dict[str, Any] = {
        "method": "post",
        "url": "/query/sparql",
    }

    _kwargs["json"] = body.to_dict()

    headers["Content-Type"] = "application/json"

    _kwargs["headers"] = headers
    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> CreateSparqlQueryResponse400Type1 | Error | CreateSparqlQueryResponse401Type1 | Error | CreateSparqlQueryResponse409Type1 | Error | CreateSparqlQueryResponse422Type1 | Error | CreateSparqlQueryResponse500Type1 | Error | QueryResourceInfoResponse | None:
    if response.status_code == 201:
        response_201 = QueryResourceInfoResponse.from_dict(response.json())



        return response_201

    if response.status_code == 400:
        def _parse_response_400(data: object) -> CreateSparqlQueryResponse400Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_400_type_0 = Error.from_dict(data)



                return response_400_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_400_type_1 = CreateSparqlQueryResponse400Type1.from_dict(data)



            return response_400_type_1

        response_400 = _parse_response_400(response.json())

        return response_400

    if response.status_code == 401:
        def _parse_response_401(data: object) -> CreateSparqlQueryResponse401Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = CreateSparqlQueryResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 409:
        def _parse_response_409(data: object) -> CreateSparqlQueryResponse409Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_409_type_0 = Error.from_dict(data)



                return response_409_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_409_type_1 = CreateSparqlQueryResponse409Type1.from_dict(data)



            return response_409_type_1

        response_409 = _parse_response_409(response.json())

        return response_409

    if response.status_code == 422:
        def _parse_response_422(data: object) -> CreateSparqlQueryResponse422Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_422_type_0 = Error.from_dict(data)



                return response_422_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_422_type_1 = CreateSparqlQueryResponse422Type1.from_dict(data)



            return response_422_type_1

        response_422 = _parse_response_422(response.json())

        return response_422

    if response.status_code == 500:
        def _parse_response_500(data: object) -> CreateSparqlQueryResponse500Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = CreateSparqlQueryResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[CreateSparqlQueryResponse400Type1 | Error | CreateSparqlQueryResponse401Type1 | Error | CreateSparqlQueryResponse409Type1 | Error | CreateSparqlQueryResponse422Type1 | Error | CreateSparqlQueryResponse500Type1 | Error | QueryResourceInfoResponse]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    *,
    client: AuthenticatedClient | Client,
    body: SparqlQueryRequest,

) -> Response[CreateSparqlQueryResponse400Type1 | Error | CreateSparqlQueryResponse401Type1 | Error | CreateSparqlQueryResponse409Type1 | Error | CreateSparqlQueryResponse422Type1 | Error | CreateSparqlQueryResponse500Type1 | Error | QueryResourceInfoResponse]:
    """ submit a sparql query request

     submit a sparql to the engine

    Args:
        body (SparqlQueryRequest):  Example: {'id': '1', 'name': 'q1', 'ontology': 'Dragons',
            'query': '"PREFIX foaf:  <http://xmlns.com/foaf/0.1/>\\\\n" +\\n "SELECT ?name\\\\n" +\\n
            "WHERE {\\\\n" +\\n  "    ?person foaf:firstName ?name .\\\\n" +\\n "    ?person rdf:type
            foaf:Person .\\\\n" +\\n "}"'}.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[CreateSparqlQueryResponse400Type1 | Error | CreateSparqlQueryResponse401Type1 | Error | CreateSparqlQueryResponse409Type1 | Error | CreateSparqlQueryResponse422Type1 | Error | CreateSparqlQueryResponse500Type1 | Error | QueryResourceInfoResponse]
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
    body: SparqlQueryRequest,

) -> CreateSparqlQueryResponse400Type1 | Error | CreateSparqlQueryResponse401Type1 | Error | CreateSparqlQueryResponse409Type1 | Error | CreateSparqlQueryResponse422Type1 | Error | CreateSparqlQueryResponse500Type1 | Error | QueryResourceInfoResponse | None:
    """ submit a sparql query request

     submit a sparql to the engine

    Args:
        body (SparqlQueryRequest):  Example: {'id': '1', 'name': 'q1', 'ontology': 'Dragons',
            'query': '"PREFIX foaf:  <http://xmlns.com/foaf/0.1/>\\\\n" +\\n "SELECT ?name\\\\n" +\\n
            "WHERE {\\\\n" +\\n  "    ?person foaf:firstName ?name .\\\\n" +\\n "    ?person rdf:type
            foaf:Person .\\\\n" +\\n "}"'}.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        CreateSparqlQueryResponse400Type1 | Error | CreateSparqlQueryResponse401Type1 | Error | CreateSparqlQueryResponse409Type1 | Error | CreateSparqlQueryResponse422Type1 | Error | CreateSparqlQueryResponse500Type1 | Error | QueryResourceInfoResponse
     """


    return sync_detailed(
        client=client,
body=body,

    ).parsed

async def asyncio_detailed(
    *,
    client: AuthenticatedClient | Client,
    body: SparqlQueryRequest,

) -> Response[CreateSparqlQueryResponse400Type1 | Error | CreateSparqlQueryResponse401Type1 | Error | CreateSparqlQueryResponse409Type1 | Error | CreateSparqlQueryResponse422Type1 | Error | CreateSparqlQueryResponse500Type1 | Error | QueryResourceInfoResponse]:
    """ submit a sparql query request

     submit a sparql to the engine

    Args:
        body (SparqlQueryRequest):  Example: {'id': '1', 'name': 'q1', 'ontology': 'Dragons',
            'query': '"PREFIX foaf:  <http://xmlns.com/foaf/0.1/>\\\\n" +\\n "SELECT ?name\\\\n" +\\n
            "WHERE {\\\\n" +\\n  "    ?person foaf:firstName ?name .\\\\n" +\\n "    ?person rdf:type
            foaf:Person .\\\\n" +\\n "}"'}.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[CreateSparqlQueryResponse400Type1 | Error | CreateSparqlQueryResponse401Type1 | Error | CreateSparqlQueryResponse409Type1 | Error | CreateSparqlQueryResponse422Type1 | Error | CreateSparqlQueryResponse500Type1 | Error | QueryResourceInfoResponse]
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
    body: SparqlQueryRequest,

) -> CreateSparqlQueryResponse400Type1 | Error | CreateSparqlQueryResponse401Type1 | Error | CreateSparqlQueryResponse409Type1 | Error | CreateSparqlQueryResponse422Type1 | Error | CreateSparqlQueryResponse500Type1 | Error | QueryResourceInfoResponse | None:
    """ submit a sparql query request

     submit a sparql to the engine

    Args:
        body (SparqlQueryRequest):  Example: {'id': '1', 'name': 'q1', 'ontology': 'Dragons',
            'query': '"PREFIX foaf:  <http://xmlns.com/foaf/0.1/>\\\\n" +\\n "SELECT ?name\\\\n" +\\n
            "WHERE {\\\\n" +\\n  "    ?person foaf:firstName ?name .\\\\n" +\\n "    ?person rdf:type
            foaf:Person .\\\\n" +\\n "}"'}.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        CreateSparqlQueryResponse400Type1 | Error | CreateSparqlQueryResponse401Type1 | Error | CreateSparqlQueryResponse409Type1 | Error | CreateSparqlQueryResponse422Type1 | Error | CreateSparqlQueryResponse500Type1 | Error | QueryResourceInfoResponse
     """


    return (await asyncio_detailed(
        client=client,
body=body,

    )).parsed
