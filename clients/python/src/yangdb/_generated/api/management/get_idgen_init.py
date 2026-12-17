from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.error import Error
from ...models.get_idgen_init_response_401_type_1 import GetIdgenInitResponse401Type1
from ...models.get_idgen_init_response_403_type_1 import GetIdgenInitResponse403Type1
from ...models.get_idgen_init_response_500_type_1 import GetIdgenInitResponse500Type1
from typing import cast



def _get_kwargs(
    *,
    names: str,

) -> dict[str, Any]:
    

    

    params: dict[str, Any] = {}

    params["names"] = names


    params = {k: v for k, v in params.items() if v is not UNSET and v is not None}


    _kwargs: dict[str, Any] = {
        "method": "get",
        "url": "/idgen/init",
        "params": params,
    }


    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Any | Error | GetIdgenInitResponse401Type1 | Error | GetIdgenInitResponse403Type1 | Error | GetIdgenInitResponse500Type1 | None:
    if response.status_code == 200:
        response_200 = cast(Any, None)
        return response_200

    if response.status_code == 401:
        def _parse_response_401(data: object) -> Error | GetIdgenInitResponse401Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = GetIdgenInitResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 403:
        def _parse_response_403(data: object) -> Error | GetIdgenInitResponse403Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_403_type_0 = Error.from_dict(data)



                return response_403_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_403_type_1 = GetIdgenInitResponse403Type1.from_dict(data)



            return response_403_type_1

        response_403 = _parse_response_403(response.json())

        return response_403

    if response.status_code == 500:
        def _parse_response_500(data: object) -> Error | GetIdgenInitResponse500Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = GetIdgenInitResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[Any | Error | GetIdgenInitResponse401Type1 | Error | GetIdgenInitResponse403Type1 | Error | GetIdgenInitResponse500Type1]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    *,
    client: AuthenticatedClient | Client,
    names: str,

) -> Response[Any | Error | GetIdgenInitResponse401Type1 | Error | GetIdgenInitResponse403Type1 | Error | GetIdgenInitResponse500Type1]:
    """ Init DB id Sequencer

     Initialize DB id Sequencer tables

    Args:
        names (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Any | Error | GetIdgenInitResponse401Type1 | Error | GetIdgenInitResponse403Type1 | Error | GetIdgenInitResponse500Type1]
     """


    kwargs = _get_kwargs(
        names=names,

    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)

def sync(
    *,
    client: AuthenticatedClient | Client,
    names: str,

) -> Any | Error | GetIdgenInitResponse401Type1 | Error | GetIdgenInitResponse403Type1 | Error | GetIdgenInitResponse500Type1 | None:
    """ Init DB id Sequencer

     Initialize DB id Sequencer tables

    Args:
        names (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Any | Error | GetIdgenInitResponse401Type1 | Error | GetIdgenInitResponse403Type1 | Error | GetIdgenInitResponse500Type1
     """


    return sync_detailed(
        client=client,
names=names,

    ).parsed

async def asyncio_detailed(
    *,
    client: AuthenticatedClient | Client,
    names: str,

) -> Response[Any | Error | GetIdgenInitResponse401Type1 | Error | GetIdgenInitResponse403Type1 | Error | GetIdgenInitResponse500Type1]:
    """ Init DB id Sequencer

     Initialize DB id Sequencer tables

    Args:
        names (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Any | Error | GetIdgenInitResponse401Type1 | Error | GetIdgenInitResponse403Type1 | Error | GetIdgenInitResponse500Type1]
     """


    kwargs = _get_kwargs(
        names=names,

    )

    response = await client.get_async_httpx_client().request(
        **kwargs
    )

    return _build_response(client=client, response=response)

async def asyncio(
    *,
    client: AuthenticatedClient | Client,
    names: str,

) -> Any | Error | GetIdgenInitResponse401Type1 | Error | GetIdgenInitResponse403Type1 | Error | GetIdgenInitResponse500Type1 | None:
    """ Init DB id Sequencer

     Initialize DB id Sequencer tables

    Args:
        names (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Any | Error | GetIdgenInitResponse401Type1 | Error | GetIdgenInitResponse403Type1 | Error | GetIdgenInitResponse500Type1
     """


    return (await asyncio_detailed(
        client=client,
names=names,

    )).parsed
