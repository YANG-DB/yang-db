from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.error import Error
from ...models.get_internal_statistics_provider_name_response_401_type_1 import GetInternalStatisticsProviderNameResponse401Type1
from ...models.get_internal_statistics_provider_name_response_403_type_1 import GetInternalStatisticsProviderNameResponse403Type1
from ...models.get_internal_statistics_provider_name_response_500_type_1 import GetInternalStatisticsProviderNameResponse500Type1
from typing import cast



def _get_kwargs(
    
) -> dict[str, Any]:
    

    

    

    _kwargs: dict[str, Any] = {
        "method": "get",
        "url": "/internal/statisticsProvider/name",
    }


    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Any | Error | GetInternalStatisticsProviderNameResponse401Type1 | Error | GetInternalStatisticsProviderNameResponse403Type1 | Error | GetInternalStatisticsProviderNameResponse500Type1 | None:
    if response.status_code == 200:
        response_200 = response.json()
        return response_200

    if response.status_code == 401:
        def _parse_response_401(data: object) -> Error | GetInternalStatisticsProviderNameResponse401Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = GetInternalStatisticsProviderNameResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 403:
        def _parse_response_403(data: object) -> Error | GetInternalStatisticsProviderNameResponse403Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_403_type_0 = Error.from_dict(data)



                return response_403_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_403_type_1 = GetInternalStatisticsProviderNameResponse403Type1.from_dict(data)



            return response_403_type_1

        response_403 = _parse_response_403(response.json())

        return response_403

    if response.status_code == 500:
        def _parse_response_500(data: object) -> Error | GetInternalStatisticsProviderNameResponse500Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = GetInternalStatisticsProviderNameResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[Any | Error | GetInternalStatisticsProviderNameResponse401Type1 | Error | GetInternalStatisticsProviderNameResponse403Type1 | Error | GetInternalStatisticsProviderNameResponse500Type1]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    *,
    client: AuthenticatedClient | Client,

) -> Response[Any | Error | GetInternalStatisticsProviderNameResponse401Type1 | Error | GetInternalStatisticsProviderNameResponse403Type1 | Error | GetInternalStatisticsProviderNameResponse500Type1]:
    """ The planner's statistics provider

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Any | Error | GetInternalStatisticsProviderNameResponse401Type1 | Error | GetInternalStatisticsProviderNameResponse403Type1 | Error | GetInternalStatisticsProviderNameResponse500Type1]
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

) -> Any | Error | GetInternalStatisticsProviderNameResponse401Type1 | Error | GetInternalStatisticsProviderNameResponse403Type1 | Error | GetInternalStatisticsProviderNameResponse500Type1 | None:
    """ The planner's statistics provider

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Any | Error | GetInternalStatisticsProviderNameResponse401Type1 | Error | GetInternalStatisticsProviderNameResponse403Type1 | Error | GetInternalStatisticsProviderNameResponse500Type1
     """


    return sync_detailed(
        client=client,

    ).parsed

async def asyncio_detailed(
    *,
    client: AuthenticatedClient | Client,

) -> Response[Any | Error | GetInternalStatisticsProviderNameResponse401Type1 | Error | GetInternalStatisticsProviderNameResponse403Type1 | Error | GetInternalStatisticsProviderNameResponse500Type1]:
    """ The planner's statistics provider

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Any | Error | GetInternalStatisticsProviderNameResponse401Type1 | Error | GetInternalStatisticsProviderNameResponse403Type1 | Error | GetInternalStatisticsProviderNameResponse500Type1]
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

) -> Any | Error | GetInternalStatisticsProviderNameResponse401Type1 | Error | GetInternalStatisticsProviderNameResponse403Type1 | Error | GetInternalStatisticsProviderNameResponse500Type1 | None:
    """ The planner's statistics provider

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Any | Error | GetInternalStatisticsProviderNameResponse401Type1 | Error | GetInternalStatisticsProviderNameResponse403Type1 | Error | GetInternalStatisticsProviderNameResponse500Type1
     """


    return (await asyncio_detailed(
        client=client,

    )).parsed
