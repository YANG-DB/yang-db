from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.error import Error
from ...models.list_ontologies_response_401_type_1 import ListOntologiesResponse401Type1
from ...models.list_ontologies_response_500_type_1 import ListOntologiesResponse500Type1
from ...models.ontology_list_response import OntologyListResponse
from typing import cast



def _get_kwargs(
    
) -> dict[str, Any]:
    

    

    

    _kwargs: dict[str, Any] = {
        "method": "get",
        "url": "/catalog/ontology",
    }


    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Error | ListOntologiesResponse401Type1 | Error | ListOntologiesResponse500Type1 | OntologyListResponse | None:
    if response.status_code == 200:
        response_200 = OntologyListResponse.from_dict(response.json())



        return response_200

    if response.status_code == 401:
        def _parse_response_401(data: object) -> Error | ListOntologiesResponse401Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = ListOntologiesResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 500:
        def _parse_response_500(data: object) -> Error | ListOntologiesResponse500Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = ListOntologiesResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[Error | ListOntologiesResponse401Type1 | Error | ListOntologiesResponse500Type1 | OntologyListResponse]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    *,
    client: AuthenticatedClient | Client,

) -> Response[Error | ListOntologiesResponse401Type1 | Error | ListOntologiesResponse500Type1 | OntologyListResponse]:
    """ Get all Ontology catalog resources

     Ontology catalog resources

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Error | ListOntologiesResponse401Type1 | Error | ListOntologiesResponse500Type1 | OntologyListResponse]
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

) -> Error | ListOntologiesResponse401Type1 | Error | ListOntologiesResponse500Type1 | OntologyListResponse | None:
    """ Get all Ontology catalog resources

     Ontology catalog resources

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Error | ListOntologiesResponse401Type1 | Error | ListOntologiesResponse500Type1 | OntologyListResponse
     """


    return sync_detailed(
        client=client,

    ).parsed

async def asyncio_detailed(
    *,
    client: AuthenticatedClient | Client,

) -> Response[Error | ListOntologiesResponse401Type1 | Error | ListOntologiesResponse500Type1 | OntologyListResponse]:
    """ Get all Ontology catalog resources

     Ontology catalog resources

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Error | ListOntologiesResponse401Type1 | Error | ListOntologiesResponse500Type1 | OntologyListResponse]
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

) -> Error | ListOntologiesResponse401Type1 | Error | ListOntologiesResponse500Type1 | OntologyListResponse | None:
    """ Get all Ontology catalog resources

     Ontology catalog resources

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Error | ListOntologiesResponse401Type1 | Error | ListOntologiesResponse500Type1 | OntologyListResponse
     """


    return (await asyncio_detailed(
        client=client,

    )).parsed
