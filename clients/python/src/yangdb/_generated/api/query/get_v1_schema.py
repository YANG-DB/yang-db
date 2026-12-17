from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.error import Error
from ...models.get_v1_schema_response_200 import GetV1SchemaResponse200
from ...models.get_v1_schema_response_401_type_1 import GetV1SchemaResponse401Type1
from ...models.get_v1_schema_response_500_type_1 import GetV1SchemaResponse500Type1
from typing import cast



def _get_kwargs(
    
) -> dict[str, Any]:
    

    

    

    _kwargs: dict[str, Any] = {
        "method": "get",
        "url": "/query/v1/schema",
    }


    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Error | GetV1SchemaResponse401Type1 | Error | GetV1SchemaResponse500Type1 | GetV1SchemaResponse200 | None:
    if response.status_code == 200:
        response_200 = GetV1SchemaResponse200.from_dict(response.json())



        return response_200

    if response.status_code == 401:
        def _parse_response_401(data: object) -> Error | GetV1SchemaResponse401Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = GetV1SchemaResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 500:
        def _parse_response_500(data: object) -> Error | GetV1SchemaResponse500Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = GetV1SchemaResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[Error | GetV1SchemaResponse401Type1 | Error | GetV1SchemaResponse500Type1 | GetV1SchemaResponse200]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    *,
    client: AuthenticatedClient | Client,

) -> Response[Error | GetV1SchemaResponse401Type1 | Error | GetV1SchemaResponse500Type1 | GetV1SchemaResponse200]:
    """ The V1 query JSON Schema

     The JSON Schema (draft 2020-12) of a V1 query, the body of the /query/v1 routes. Rules beyond the
    schema: docs/spec/v1/rules.md in the repository.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Error | GetV1SchemaResponse401Type1 | Error | GetV1SchemaResponse500Type1 | GetV1SchemaResponse200]
     """


    kwargs = _get_kwargs(
        
    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)

def sync(
    *,
    client: AuthenticatedClient | Client,

) -> Error | GetV1SchemaResponse401Type1 | Error | GetV1SchemaResponse500Type1 | GetV1SchemaResponse200 | None:
    """ The V1 query JSON Schema

     The JSON Schema (draft 2020-12) of a V1 query, the body of the /query/v1 routes. Rules beyond the
    schema: docs/spec/v1/rules.md in the repository.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Error | GetV1SchemaResponse401Type1 | Error | GetV1SchemaResponse500Type1 | GetV1SchemaResponse200
     """


    return sync_detailed(
        client=client,

    ).parsed

async def asyncio_detailed(
    *,
    client: AuthenticatedClient | Client,

) -> Response[Error | GetV1SchemaResponse401Type1 | Error | GetV1SchemaResponse500Type1 | GetV1SchemaResponse200]:
    """ The V1 query JSON Schema

     The JSON Schema (draft 2020-12) of a V1 query, the body of the /query/v1 routes. Rules beyond the
    schema: docs/spec/v1/rules.md in the repository.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Error | GetV1SchemaResponse401Type1 | Error | GetV1SchemaResponse500Type1 | GetV1SchemaResponse200]
     """


    kwargs = _get_kwargs(
        
    )

    response = await client.get_async_httpx_client().request(
        **kwargs
    )

    return _build_response(client=client, response=response)

async def asyncio(
    *,
    client: AuthenticatedClient | Client,

) -> Error | GetV1SchemaResponse401Type1 | Error | GetV1SchemaResponse500Type1 | GetV1SchemaResponse200 | None:
    """ The V1 query JSON Schema

     The JSON Schema (draft 2020-12) of a V1 query, the body of the /query/v1 routes. Rules beyond the
    schema: docs/spec/v1/rules.md in the repository.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Error | GetV1SchemaResponse401Type1 | Error | GetV1SchemaResponse500Type1 | GetV1SchemaResponse200
     """


    return (await asyncio_detailed(
        client=client,

    )).parsed
