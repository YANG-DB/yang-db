from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.create_query_in_language_response_400_type_1 import CreateQueryInLanguageResponse400Type1
from ...models.create_query_in_language_response_401_type_1 import CreateQueryInLanguageResponse401Type1
from ...models.create_query_in_language_response_404_type_1 import CreateQueryInLanguageResponse404Type1
from ...models.create_query_in_language_response_409_type_1 import CreateQueryInLanguageResponse409Type1
from ...models.create_query_in_language_response_422_type_1 import CreateQueryInLanguageResponse422Type1
from ...models.create_query_in_language_response_500_type_1 import CreateQueryInLanguageResponse500Type1
from ...models.cypher_query_request import CypherQueryRequest
from ...models.error import Error
from ...models.graph_ql_query_request import GraphQLQueryRequest
from ...models.query_request import QueryRequest
from ...models.query_resource_info_response import QueryResourceInfoResponse
from ...models.sparql_query_request import SparqlQueryRequest
from typing import cast



def _get_kwargs(
    id: str,
    *,
    body: CypherQueryRequest | GraphQLQueryRequest | QueryRequest | SparqlQueryRequest,

) -> dict[str, Any]:
    headers: dict[str, Any] = {}


    

    

    _kwargs: dict[str, Any] = {
        "method": "post",
        "url": "/query/{id}".format(id=quote(str(id), safe=""),),
    }

    
    if isinstance(body, QueryRequest):
        _kwargs["json"] = body.to_dict()
    elif isinstance(body, CypherQueryRequest):
        _kwargs["json"] = body.to_dict()
    elif isinstance(body, GraphQLQueryRequest):
        _kwargs["json"] = body.to_dict()
    else:
        _kwargs["json"] = body.to_dict()


    headers["Content-Type"] = "application/json"

    _kwargs["headers"] = headers
    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> CreateQueryInLanguageResponse400Type1 | Error | CreateQueryInLanguageResponse401Type1 | Error | CreateQueryInLanguageResponse404Type1 | Error | CreateQueryInLanguageResponse409Type1 | Error | CreateQueryInLanguageResponse422Type1 | Error | CreateQueryInLanguageResponse500Type1 | Error | QueryResourceInfoResponse | None:
    if response.status_code == 201:
        response_201 = QueryResourceInfoResponse.from_dict(response.json())



        return response_201

    if response.status_code == 400:
        def _parse_response_400(data: object) -> CreateQueryInLanguageResponse400Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_400_type_0 = Error.from_dict(data)



                return response_400_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_400_type_1 = CreateQueryInLanguageResponse400Type1.from_dict(data)



            return response_400_type_1

        response_400 = _parse_response_400(response.json())

        return response_400

    if response.status_code == 401:
        def _parse_response_401(data: object) -> CreateQueryInLanguageResponse401Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = CreateQueryInLanguageResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 404:
        def _parse_response_404(data: object) -> CreateQueryInLanguageResponse404Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_404_type_0 = Error.from_dict(data)



                return response_404_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_404_type_1 = CreateQueryInLanguageResponse404Type1.from_dict(data)



            return response_404_type_1

        response_404 = _parse_response_404(response.json())

        return response_404

    if response.status_code == 409:
        def _parse_response_409(data: object) -> CreateQueryInLanguageResponse409Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_409_type_0 = Error.from_dict(data)



                return response_409_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_409_type_1 = CreateQueryInLanguageResponse409Type1.from_dict(data)



            return response_409_type_1

        response_409 = _parse_response_409(response.json())

        return response_409

    if response.status_code == 422:
        def _parse_response_422(data: object) -> CreateQueryInLanguageResponse422Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_422_type_0 = Error.from_dict(data)



                return response_422_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_422_type_1 = CreateQueryInLanguageResponse422Type1.from_dict(data)



            return response_422_type_1

        response_422 = _parse_response_422(response.json())

        return response_422

    if response.status_code == 500:
        def _parse_response_500(data: object) -> CreateQueryInLanguageResponse500Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = CreateQueryInLanguageResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[CreateQueryInLanguageResponse400Type1 | Error | CreateQueryInLanguageResponse401Type1 | Error | CreateQueryInLanguageResponse404Type1 | Error | CreateQueryInLanguageResponse409Type1 | Error | CreateQueryInLanguageResponse422Type1 | Error | CreateQueryInLanguageResponse500Type1 | Error | QueryResourceInfoResponse]:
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
    body: CypherQueryRequest | GraphQLQueryRequest | QueryRequest | SparqlQueryRequest,

) -> Response[CreateQueryInLanguageResponse400Type1 | Error | CreateQueryInLanguageResponse401Type1 | Error | CreateQueryInLanguageResponse404Type1 | Error | CreateQueryInLanguageResponse409Type1 | Error | CreateQueryInLanguageResponse422Type1 | Error | CreateQueryInLanguageResponse500Type1 | Error | QueryResourceInfoResponse]:
    """ Create a query in any registered language

     Here `id` is the language name. Any registered language: v1, cypher, graphQL, sparql; an unknown one
    answers 404 with the list.

    Args:
        id (str):
        body (CypherQueryRequest | GraphQLQueryRequest | QueryRequest | SparqlQueryRequest):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[CreateQueryInLanguageResponse400Type1 | Error | CreateQueryInLanguageResponse401Type1 | Error | CreateQueryInLanguageResponse404Type1 | Error | CreateQueryInLanguageResponse409Type1 | Error | CreateQueryInLanguageResponse422Type1 | Error | CreateQueryInLanguageResponse500Type1 | Error | QueryResourceInfoResponse]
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
    body: CypherQueryRequest | GraphQLQueryRequest | QueryRequest | SparqlQueryRequest,

) -> CreateQueryInLanguageResponse400Type1 | Error | CreateQueryInLanguageResponse401Type1 | Error | CreateQueryInLanguageResponse404Type1 | Error | CreateQueryInLanguageResponse409Type1 | Error | CreateQueryInLanguageResponse422Type1 | Error | CreateQueryInLanguageResponse500Type1 | Error | QueryResourceInfoResponse | None:
    """ Create a query in any registered language

     Here `id` is the language name. Any registered language: v1, cypher, graphQL, sparql; an unknown one
    answers 404 with the list.

    Args:
        id (str):
        body (CypherQueryRequest | GraphQLQueryRequest | QueryRequest | SparqlQueryRequest):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        CreateQueryInLanguageResponse400Type1 | Error | CreateQueryInLanguageResponse401Type1 | Error | CreateQueryInLanguageResponse404Type1 | Error | CreateQueryInLanguageResponse409Type1 | Error | CreateQueryInLanguageResponse422Type1 | Error | CreateQueryInLanguageResponse500Type1 | Error | QueryResourceInfoResponse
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
    body: CypherQueryRequest | GraphQLQueryRequest | QueryRequest | SparqlQueryRequest,

) -> Response[CreateQueryInLanguageResponse400Type1 | Error | CreateQueryInLanguageResponse401Type1 | Error | CreateQueryInLanguageResponse404Type1 | Error | CreateQueryInLanguageResponse409Type1 | Error | CreateQueryInLanguageResponse422Type1 | Error | CreateQueryInLanguageResponse500Type1 | Error | QueryResourceInfoResponse]:
    """ Create a query in any registered language

     Here `id` is the language name. Any registered language: v1, cypher, graphQL, sparql; an unknown one
    answers 404 with the list.

    Args:
        id (str):
        body (CypherQueryRequest | GraphQLQueryRequest | QueryRequest | SparqlQueryRequest):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[CreateQueryInLanguageResponse400Type1 | Error | CreateQueryInLanguageResponse401Type1 | Error | CreateQueryInLanguageResponse404Type1 | Error | CreateQueryInLanguageResponse409Type1 | Error | CreateQueryInLanguageResponse422Type1 | Error | CreateQueryInLanguageResponse500Type1 | Error | QueryResourceInfoResponse]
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
    body: CypherQueryRequest | GraphQLQueryRequest | QueryRequest | SparqlQueryRequest,

) -> CreateQueryInLanguageResponse400Type1 | Error | CreateQueryInLanguageResponse401Type1 | Error | CreateQueryInLanguageResponse404Type1 | Error | CreateQueryInLanguageResponse409Type1 | Error | CreateQueryInLanguageResponse422Type1 | Error | CreateQueryInLanguageResponse500Type1 | Error | QueryResourceInfoResponse | None:
    """ Create a query in any registered language

     Here `id` is the language name. Any registered language: v1, cypher, graphQL, sparql; an unknown one
    answers 404 with the list.

    Args:
        id (str):
        body (CypherQueryRequest | GraphQLQueryRequest | QueryRequest | SparqlQueryRequest):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        CreateQueryInLanguageResponse400Type1 | Error | CreateQueryInLanguageResponse401Type1 | Error | CreateQueryInLanguageResponse404Type1 | Error | CreateQueryInLanguageResponse409Type1 | Error | CreateQueryInLanguageResponse422Type1 | Error | CreateQueryInLanguageResponse500Type1 | Error | QueryResourceInfoResponse
     """


    return (await asyncio_detailed(
        id=id,
client=client,
body=body,

    )).parsed
