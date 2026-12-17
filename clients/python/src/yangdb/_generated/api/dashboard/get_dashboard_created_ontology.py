from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.error import Error
from ...models.get_dashboard_created_ontology_response_401_type_1 import GetDashboardCreatedOntologyResponse401Type1
from ...models.get_dashboard_created_ontology_response_404_type_1 import GetDashboardCreatedOntologyResponse404Type1
from ...models.get_dashboard_created_ontology_response_500_type_1 import GetDashboardCreatedOntologyResponse500Type1
from typing import cast



def _get_kwargs(
    ontology: str,

) -> dict[str, Any]:
    

    

    

    _kwargs: dict[str, Any] = {
        "method": "get",
        "url": "/dashboard/created/{ontology}".format(ontology=quote(str(ontology), safe=""),),
    }


    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Any | Error | GetDashboardCreatedOntologyResponse401Type1 | Error | GetDashboardCreatedOntologyResponse404Type1 | Error | GetDashboardCreatedOntologyResponse500Type1 | None:
    if response.status_code == 200:
        response_200 = cast(Any, None)
        return response_200

    if response.status_code == 401:
        def _parse_response_401(data: object) -> Error | GetDashboardCreatedOntologyResponse401Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = GetDashboardCreatedOntologyResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 404:
        def _parse_response_404(data: object) -> Error | GetDashboardCreatedOntologyResponse404Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_404_type_0 = Error.from_dict(data)



                return response_404_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_404_type_1 = GetDashboardCreatedOntologyResponse404Type1.from_dict(data)



            return response_404_type_1

        response_404 = _parse_response_404(response.json())

        return response_404

    if response.status_code == 500:
        def _parse_response_500(data: object) -> Error | GetDashboardCreatedOntologyResponse500Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = GetDashboardCreatedOntologyResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[Any | Error | GetDashboardCreatedOntologyResponse401Type1 | Error | GetDashboardCreatedOntologyResponse404Type1 | Error | GetDashboardCreatedOntologyResponse500Type1]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    ontology: str,
    *,
    client: AuthenticatedClient | Client,

) -> Response[Any | Error | GetDashboardCreatedOntologyResponse401Type1 | Error | GetDashboardCreatedOntologyResponse404Type1 | Error | GetDashboardCreatedOntologyResponse500Type1]:
    """ Show summery of created DB elements by creation time

     summery of time bases created DB elements

    Args:
        ontology (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Any | Error | GetDashboardCreatedOntologyResponse401Type1 | Error | GetDashboardCreatedOntologyResponse404Type1 | Error | GetDashboardCreatedOntologyResponse500Type1]
     """


    kwargs = _get_kwargs(
        ontology=ontology,

    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)

def sync(
    ontology: str,
    *,
    client: AuthenticatedClient | Client,

) -> Any | Error | GetDashboardCreatedOntologyResponse401Type1 | Error | GetDashboardCreatedOntologyResponse404Type1 | Error | GetDashboardCreatedOntologyResponse500Type1 | None:
    """ Show summery of created DB elements by creation time

     summery of time bases created DB elements

    Args:
        ontology (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Any | Error | GetDashboardCreatedOntologyResponse401Type1 | Error | GetDashboardCreatedOntologyResponse404Type1 | Error | GetDashboardCreatedOntologyResponse500Type1
     """


    return sync_detailed(
        ontology=ontology,
client=client,

    ).parsed

async def asyncio_detailed(
    ontology: str,
    *,
    client: AuthenticatedClient | Client,

) -> Response[Any | Error | GetDashboardCreatedOntologyResponse401Type1 | Error | GetDashboardCreatedOntologyResponse404Type1 | Error | GetDashboardCreatedOntologyResponse500Type1]:
    """ Show summery of created DB elements by creation time

     summery of time bases created DB elements

    Args:
        ontology (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Any | Error | GetDashboardCreatedOntologyResponse401Type1 | Error | GetDashboardCreatedOntologyResponse404Type1 | Error | GetDashboardCreatedOntologyResponse500Type1]
     """


    kwargs = _get_kwargs(
        ontology=ontology,

    )

    response = await client.get_async_httpx_client().request(
        **kwargs
    )

    return _build_response(client=client, response=response)

async def asyncio(
    ontology: str,
    *,
    client: AuthenticatedClient | Client,

) -> Any | Error | GetDashboardCreatedOntologyResponse401Type1 | Error | GetDashboardCreatedOntologyResponse404Type1 | Error | GetDashboardCreatedOntologyResponse500Type1 | None:
    """ Show summery of created DB elements by creation time

     summery of time bases created DB elements

    Args:
        ontology (str):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Any | Error | GetDashboardCreatedOntologyResponse401Type1 | Error | GetDashboardCreatedOntologyResponse404Type1 | Error | GetDashboardCreatedOntologyResponse500Type1
     """


    return (await asyncio_detailed(
        ontology=ontology,
client=client,

    )).parsed
