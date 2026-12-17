from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.error import Error
from ...models.list_api_keys_response_200_item import ListApiKeysResponse200Item
from ...models.list_api_keys_response_401_type_1 import ListApiKeysResponse401Type1
from ...models.list_api_keys_response_403_type_1 import ListApiKeysResponse403Type1
from ...models.list_api_keys_response_404_type_1 import ListApiKeysResponse404Type1
from ...models.list_api_keys_response_500_type_1 import ListApiKeysResponse500Type1
from typing import cast



def _get_kwargs(
    
) -> dict[str, Any]:
    

    

    

    _kwargs: dict[str, Any] = {
        "method": "get",
        "url": "/auth/keys",
    }


    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Error | ListApiKeysResponse401Type1 | Error | ListApiKeysResponse403Type1 | Error | ListApiKeysResponse404Type1 | Error | ListApiKeysResponse500Type1 | list[ListApiKeysResponse200Item] | None:
    if response.status_code == 200:
        response_200 = []
        _response_200 = response.json()
        for response_200_item_data in (_response_200):
            response_200_item = ListApiKeysResponse200Item.from_dict(response_200_item_data)



            response_200.append(response_200_item)

        return response_200

    if response.status_code == 401:
        def _parse_response_401(data: object) -> Error | ListApiKeysResponse401Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = ListApiKeysResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 403:
        def _parse_response_403(data: object) -> Error | ListApiKeysResponse403Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_403_type_0 = Error.from_dict(data)



                return response_403_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_403_type_1 = ListApiKeysResponse403Type1.from_dict(data)



            return response_403_type_1

        response_403 = _parse_response_403(response.json())

        return response_403

    if response.status_code == 404:
        def _parse_response_404(data: object) -> Error | ListApiKeysResponse404Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_404_type_0 = Error.from_dict(data)



                return response_404_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_404_type_1 = ListApiKeysResponse404Type1.from_dict(data)



            return response_404_type_1

        response_404 = _parse_response_404(response.json())

        return response_404

    if response.status_code == 500:
        def _parse_response_500(data: object) -> Error | ListApiKeysResponse500Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = ListApiKeysResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[Error | ListApiKeysResponse401Type1 | Error | ListApiKeysResponse403Type1 | Error | ListApiKeysResponse404Type1 | Error | ListApiKeysResponse500Type1 | list[ListApiKeysResponse200Item]]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    *,
    client: AuthenticatedClient | Client,

) -> Response[Error | ListApiKeysResponse401Type1 | Error | ListApiKeysResponse403Type1 | Error | ListApiKeysResponse404Type1 | Error | ListApiKeysResponse500Type1 | list[ListApiKeysResponse200Item]]:
    """ List API keys, without hashes (admin)

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Error | ListApiKeysResponse401Type1 | Error | ListApiKeysResponse403Type1 | Error | ListApiKeysResponse404Type1 | Error | ListApiKeysResponse500Type1 | list[ListApiKeysResponse200Item]]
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

) -> Error | ListApiKeysResponse401Type1 | Error | ListApiKeysResponse403Type1 | Error | ListApiKeysResponse404Type1 | Error | ListApiKeysResponse500Type1 | list[ListApiKeysResponse200Item] | None:
    """ List API keys, without hashes (admin)

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Error | ListApiKeysResponse401Type1 | Error | ListApiKeysResponse403Type1 | Error | ListApiKeysResponse404Type1 | Error | ListApiKeysResponse500Type1 | list[ListApiKeysResponse200Item]
     """


    return sync_detailed(
        client=client,

    ).parsed

async def asyncio_detailed(
    *,
    client: AuthenticatedClient | Client,

) -> Response[Error | ListApiKeysResponse401Type1 | Error | ListApiKeysResponse403Type1 | Error | ListApiKeysResponse404Type1 | Error | ListApiKeysResponse500Type1 | list[ListApiKeysResponse200Item]]:
    """ List API keys, without hashes (admin)

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Error | ListApiKeysResponse401Type1 | Error | ListApiKeysResponse403Type1 | Error | ListApiKeysResponse404Type1 | Error | ListApiKeysResponse500Type1 | list[ListApiKeysResponse200Item]]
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

) -> Error | ListApiKeysResponse401Type1 | Error | ListApiKeysResponse403Type1 | Error | ListApiKeysResponse404Type1 | Error | ListApiKeysResponse500Type1 | list[ListApiKeysResponse200Item] | None:
    """ List API keys, without hashes (admin)

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Error | ListApiKeysResponse401Type1 | Error | ListApiKeysResponse403Type1 | Error | ListApiKeysResponse404Type1 | Error | ListApiKeysResponse500Type1 | list[ListApiKeysResponse200Item]
     """


    return (await asyncio_detailed(
        client=client,

    )).parsed
