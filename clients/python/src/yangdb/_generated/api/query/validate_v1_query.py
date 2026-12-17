from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.error import Error
from ...models.query_validation import QueryValidation
from ...models.validate_v1_query_response_401_type_1 import ValidateV1QueryResponse401Type1
from ...models.validate_v1_query_response_500_type_1 import ValidateV1QueryResponse500Type1
from ...models.yang_dbv1_query import YangDBV1Query
from typing import cast



def _get_kwargs(
    *,
    body: YangDBV1Query,

) -> dict[str, Any]:
    headers: dict[str, Any] = {}


    

    

    _kwargs: dict[str, Any] = {
        "method": "post",
        "url": "/query/v1/validate",
    }

    _kwargs["json"] = body.to_dict()

    headers["Content-Type"] = "application/json"

    _kwargs["headers"] = headers
    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Error | ValidateV1QueryResponse401Type1 | Error | ValidateV1QueryResponse500Type1 | QueryValidation | None:
    if response.status_code == 200:
        response_200 = QueryValidation.from_dict(response.json())



        return response_200

    if response.status_code == 401:
        def _parse_response_401(data: object) -> Error | ValidateV1QueryResponse401Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = ValidateV1QueryResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 500:
        def _parse_response_500(data: object) -> Error | ValidateV1QueryResponse500Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = ValidateV1QueryResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[Error | ValidateV1QueryResponse401Type1 | Error | ValidateV1QueryResponse500Type1 | QueryValidation]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    *,
    client: AuthenticatedClient | Client,
    body: YangDBV1Query,

) -> Response[Error | ValidateV1QueryResponse401Type1 | Error | ValidateV1QueryResponse500Type1 | QueryValidation]:
    """ submit & validate V1 query directly

     submit & validate a query to the engine

    Args:
        body (YangDBV1Query): A V1 query: the body of POST /query/v1 (JSON Schema also served at
            `GET /query/v1/schema`, docs/spec/v1 in the repository). Wire format of a V1 query, the
            body of POST /fuse/query/v1. A query is a flat list of elements; elements refer to each
            other by eNum through 'next' and 'b'. The core element types are specified in full and
            reject unknown fields (the engine silently ignores them). Element and constraint types
            outside the core are accepted as 'extension' types with an open shape. Rules a JSON Schema
            cannot express (references point at existing eNums, eNums are unique, no cycles, entities
            and relations alternate, names exist in the ontology) are in docs/spec/v1/README.md.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Error | ValidateV1QueryResponse401Type1 | Error | ValidateV1QueryResponse500Type1 | QueryValidation]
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
    body: YangDBV1Query,

) -> Error | ValidateV1QueryResponse401Type1 | Error | ValidateV1QueryResponse500Type1 | QueryValidation | None:
    """ submit & validate V1 query directly

     submit & validate a query to the engine

    Args:
        body (YangDBV1Query): A V1 query: the body of POST /query/v1 (JSON Schema also served at
            `GET /query/v1/schema`, docs/spec/v1 in the repository). Wire format of a V1 query, the
            body of POST /fuse/query/v1. A query is a flat list of elements; elements refer to each
            other by eNum through 'next' and 'b'. The core element types are specified in full and
            reject unknown fields (the engine silently ignores them). Element and constraint types
            outside the core are accepted as 'extension' types with an open shape. Rules a JSON Schema
            cannot express (references point at existing eNums, eNums are unique, no cycles, entities
            and relations alternate, names exist in the ontology) are in docs/spec/v1/README.md.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Error | ValidateV1QueryResponse401Type1 | Error | ValidateV1QueryResponse500Type1 | QueryValidation
     """


    return sync_detailed(
        client=client,
body=body,

    ).parsed

async def asyncio_detailed(
    *,
    client: AuthenticatedClient | Client,
    body: YangDBV1Query,

) -> Response[Error | ValidateV1QueryResponse401Type1 | Error | ValidateV1QueryResponse500Type1 | QueryValidation]:
    """ submit & validate V1 query directly

     submit & validate a query to the engine

    Args:
        body (YangDBV1Query): A V1 query: the body of POST /query/v1 (JSON Schema also served at
            `GET /query/v1/schema`, docs/spec/v1 in the repository). Wire format of a V1 query, the
            body of POST /fuse/query/v1. A query is a flat list of elements; elements refer to each
            other by eNum through 'next' and 'b'. The core element types are specified in full and
            reject unknown fields (the engine silently ignores them). Element and constraint types
            outside the core are accepted as 'extension' types with an open shape. Rules a JSON Schema
            cannot express (references point at existing eNums, eNums are unique, no cycles, entities
            and relations alternate, names exist in the ontology) are in docs/spec/v1/README.md.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Error | ValidateV1QueryResponse401Type1 | Error | ValidateV1QueryResponse500Type1 | QueryValidation]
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
    body: YangDBV1Query,

) -> Error | ValidateV1QueryResponse401Type1 | Error | ValidateV1QueryResponse500Type1 | QueryValidation | None:
    """ submit & validate V1 query directly

     submit & validate a query to the engine

    Args:
        body (YangDBV1Query): A V1 query: the body of POST /query/v1 (JSON Schema also served at
            `GET /query/v1/schema`, docs/spec/v1 in the repository). Wire format of a V1 query, the
            body of POST /fuse/query/v1. A query is a flat list of elements; elements refer to each
            other by eNum through 'next' and 'b'. The core element types are specified in full and
            reject unknown fields (the engine silently ignores them). Element and constraint types
            outside the core are accepted as 'extension' types with an open shape. Rules a JSON Schema
            cannot express (references point at existing eNums, eNums are unique, no cycles, entities
            and relations alternate, names exist in the ontology) are in docs/spec/v1/README.md.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Error | ValidateV1QueryResponse401Type1 | Error | ValidateV1QueryResponse500Type1 | QueryValidation
     """


    return (await asyncio_detailed(
        client=client,
body=body,

    )).parsed
