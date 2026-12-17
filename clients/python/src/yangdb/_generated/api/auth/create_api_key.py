from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.create_api_key_body import CreateApiKeyBody
from ...models.create_api_key_response_201 import CreateApiKeyResponse201
from ...models.create_api_key_response_400_type_1 import CreateApiKeyResponse400Type1
from ...models.create_api_key_response_401_type_1 import CreateApiKeyResponse401Type1
from ...models.create_api_key_response_403_type_1 import CreateApiKeyResponse403Type1
from ...models.create_api_key_response_404_type_1 import CreateApiKeyResponse404Type1
from ...models.create_api_key_response_409_type_1 import CreateApiKeyResponse409Type1
from ...models.create_api_key_response_500_type_1 import CreateApiKeyResponse500Type1
from ...models.error import Error
from typing import cast



def _get_kwargs(
    *,
    body: CreateApiKeyBody,

) -> dict[str, Any]:
    headers: dict[str, Any] = {}


    

    

    _kwargs: dict[str, Any] = {
        "method": "post",
        "url": "/auth/keys",
    }

    _kwargs["json"] = body.to_dict()

    headers["Content-Type"] = "application/json"

    _kwargs["headers"] = headers
    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> CreateApiKeyResponse201 | CreateApiKeyResponse400Type1 | Error | CreateApiKeyResponse401Type1 | Error | CreateApiKeyResponse403Type1 | Error | CreateApiKeyResponse404Type1 | Error | CreateApiKeyResponse409Type1 | Error | CreateApiKeyResponse500Type1 | Error | None:
    if response.status_code == 201:
        response_201 = CreateApiKeyResponse201.from_dict(response.json())



        return response_201

    if response.status_code == 400:
        def _parse_response_400(data: object) -> CreateApiKeyResponse400Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_400_type_0 = Error.from_dict(data)



                return response_400_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_400_type_1 = CreateApiKeyResponse400Type1.from_dict(data)



            return response_400_type_1

        response_400 = _parse_response_400(response.json())

        return response_400

    if response.status_code == 401:
        def _parse_response_401(data: object) -> CreateApiKeyResponse401Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = CreateApiKeyResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 403:
        def _parse_response_403(data: object) -> CreateApiKeyResponse403Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_403_type_0 = Error.from_dict(data)



                return response_403_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_403_type_1 = CreateApiKeyResponse403Type1.from_dict(data)



            return response_403_type_1

        response_403 = _parse_response_403(response.json())

        return response_403

    if response.status_code == 404:
        def _parse_response_404(data: object) -> CreateApiKeyResponse404Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_404_type_0 = Error.from_dict(data)



                return response_404_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_404_type_1 = CreateApiKeyResponse404Type1.from_dict(data)



            return response_404_type_1

        response_404 = _parse_response_404(response.json())

        return response_404

    if response.status_code == 409:
        def _parse_response_409(data: object) -> CreateApiKeyResponse409Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_409_type_0 = Error.from_dict(data)



                return response_409_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_409_type_1 = CreateApiKeyResponse409Type1.from_dict(data)



            return response_409_type_1

        response_409 = _parse_response_409(response.json())

        return response_409

    if response.status_code == 500:
        def _parse_response_500(data: object) -> CreateApiKeyResponse500Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = CreateApiKeyResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[CreateApiKeyResponse201 | CreateApiKeyResponse400Type1 | Error | CreateApiKeyResponse401Type1 | Error | CreateApiKeyResponse403Type1 | Error | CreateApiKeyResponse404Type1 | Error | CreateApiKeyResponse409Type1 | Error | CreateApiKeyResponse500Type1 | Error]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    *,
    client: AuthenticatedClient | Client,
    body: CreateApiKeyBody,

) -> Response[CreateApiKeyResponse201 | CreateApiKeyResponse400Type1 | Error | CreateApiKeyResponse401Type1 | Error | CreateApiKeyResponse403Type1 | Error | CreateApiKeyResponse404Type1 | Error | CreateApiKeyResponse409Type1 | Error | CreateApiKeyResponse500Type1 | Error]:
    """ Create an API key (admin); the key is shown once

    Args:
        body (CreateApiKeyBody):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[CreateApiKeyResponse201 | CreateApiKeyResponse400Type1 | Error | CreateApiKeyResponse401Type1 | Error | CreateApiKeyResponse403Type1 | Error | CreateApiKeyResponse404Type1 | Error | CreateApiKeyResponse409Type1 | Error | CreateApiKeyResponse500Type1 | Error]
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
    body: CreateApiKeyBody,

) -> CreateApiKeyResponse201 | CreateApiKeyResponse400Type1 | Error | CreateApiKeyResponse401Type1 | Error | CreateApiKeyResponse403Type1 | Error | CreateApiKeyResponse404Type1 | Error | CreateApiKeyResponse409Type1 | Error | CreateApiKeyResponse500Type1 | Error | None:
    """ Create an API key (admin); the key is shown once

    Args:
        body (CreateApiKeyBody):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        CreateApiKeyResponse201 | CreateApiKeyResponse400Type1 | Error | CreateApiKeyResponse401Type1 | Error | CreateApiKeyResponse403Type1 | Error | CreateApiKeyResponse404Type1 | Error | CreateApiKeyResponse409Type1 | Error | CreateApiKeyResponse500Type1 | Error
     """


    return sync_detailed(
        client=client,
body=body,

    ).parsed

async def asyncio_detailed(
    *,
    client: AuthenticatedClient | Client,
    body: CreateApiKeyBody,

) -> Response[CreateApiKeyResponse201 | CreateApiKeyResponse400Type1 | Error | CreateApiKeyResponse401Type1 | Error | CreateApiKeyResponse403Type1 | Error | CreateApiKeyResponse404Type1 | Error | CreateApiKeyResponse409Type1 | Error | CreateApiKeyResponse500Type1 | Error]:
    """ Create an API key (admin); the key is shown once

    Args:
        body (CreateApiKeyBody):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[CreateApiKeyResponse201 | CreateApiKeyResponse400Type1 | Error | CreateApiKeyResponse401Type1 | Error | CreateApiKeyResponse403Type1 | Error | CreateApiKeyResponse404Type1 | Error | CreateApiKeyResponse409Type1 | Error | CreateApiKeyResponse500Type1 | Error]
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
    body: CreateApiKeyBody,

) -> CreateApiKeyResponse201 | CreateApiKeyResponse400Type1 | Error | CreateApiKeyResponse401Type1 | Error | CreateApiKeyResponse403Type1 | Error | CreateApiKeyResponse404Type1 | Error | CreateApiKeyResponse409Type1 | Error | CreateApiKeyResponse500Type1 | Error | None:
    """ Create an API key (admin); the key is shown once

    Args:
        body (CreateApiKeyBody):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        CreateApiKeyResponse201 | CreateApiKeyResponse400Type1 | Error | CreateApiKeyResponse401Type1 | Error | CreateApiKeyResponse403Type1 | Error | CreateApiKeyResponse404Type1 | Error | CreateApiKeyResponse409Type1 | Error | CreateApiKeyResponse500Type1 | Error
     """


    return (await asyncio_detailed(
        client=client,
body=body,

    )).parsed
