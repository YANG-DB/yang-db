from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.add_ontology_response_400_type_1 import AddOntologyResponse400Type1
from ...models.add_ontology_response_401_type_1 import AddOntologyResponse401Type1
from ...models.add_ontology_response_403_type_1 import AddOntologyResponse403Type1
from ...models.add_ontology_response_500_type_1 import AddOntologyResponse500Type1
from ...models.error import Error
from ...models.ontology import Ontology
from ...models.ontology_response import OntologyResponse
from typing import cast



def _get_kwargs(
    *,
    body: Ontology,

) -> dict[str, Any]:
    headers: dict[str, Any] = {}


    

    

    _kwargs: dict[str, Any] = {
        "method": "post",
        "url": "/catalog/ontology",
    }

    _kwargs["json"] = body.to_dict()

    headers["Content-Type"] = "application/json"

    _kwargs["headers"] = headers
    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> AddOntologyResponse400Type1 | Error | AddOntologyResponse401Type1 | Error | AddOntologyResponse403Type1 | Error | AddOntologyResponse500Type1 | Error | OntologyResponse | None:
    if response.status_code == 200:
        response_200 = OntologyResponse.from_dict(response.json())



        return response_200

    if response.status_code == 400:
        def _parse_response_400(data: object) -> AddOntologyResponse400Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_400_type_0 = Error.from_dict(data)



                return response_400_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_400_type_1 = AddOntologyResponse400Type1.from_dict(data)



            return response_400_type_1

        response_400 = _parse_response_400(response.json())

        return response_400

    if response.status_code == 401:
        def _parse_response_401(data: object) -> AddOntologyResponse401Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = AddOntologyResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 403:
        def _parse_response_403(data: object) -> AddOntologyResponse403Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_403_type_0 = Error.from_dict(data)



                return response_403_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_403_type_1 = AddOntologyResponse403Type1.from_dict(data)



            return response_403_type_1

        response_403 = _parse_response_403(response.json())

        return response_403

    if response.status_code == 500:
        def _parse_response_500(data: object) -> AddOntologyResponse500Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = AddOntologyResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[AddOntologyResponse400Type1 | Error | AddOntologyResponse401Type1 | Error | AddOntologyResponse403Type1 | Error | AddOntologyResponse500Type1 | Error | OntologyResponse]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    *,
    client: AuthenticatedClient | Client,
    body: Ontology,

) -> Response[AddOntologyResponse400Type1 | Error | AddOntologyResponse401Type1 | Error | AddOntologyResponse403Type1 | Error | AddOntologyResponse500Type1 | Error | OntologyResponse]:
    """ add an ontology to catalog

     add an ontology to catalog

    Args:
        body (Ontology): An ontology: the entity and relationship types and their properties.
            Empty and unset fields are left out. Example: {'ont': 'LesMiserables', 'entityTypes':
            [{'eType': 'Person', 'name': 'Person', 'metadata': [], 'properties': ['id', 'firstName',
            'lastName', 'gender', 'birthDate', 'deathDate', 'name']}], 'relationshipTypes': [{'rType':
            'Know', 'name': 'Know', 'directional': True, 'ePairs': [{'eTypeA': 'Person', 'eTypeB':
            'Person'}], 'metadata': [], 'properties': ['id', 'startDate']}], 'properties': [{'pType':
            'id', 'name': 'id', 'type': 'string'}, {'pType': 'firstName', 'name': 'firstName', 'type':
            'string'}, {'pType': 'lastName', 'name': 'lastName', 'type': 'string'}, {'pType':
            'gender', 'name': 'gender', 'type': 'string'}, {'pType': 'birthDate', 'name': 'birthDate',
            'type': 'date'}, {'pType': 'startDate', 'name': 'startDate', 'type': 'date'}, {'pType':
            'deathDate', 'name': 'deathDate', 'type': 'string'}, {'pType': 'name', 'name': 'name',
            'type': 'string'}]}.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[AddOntologyResponse400Type1 | Error | AddOntologyResponse401Type1 | Error | AddOntologyResponse403Type1 | Error | AddOntologyResponse500Type1 | Error | OntologyResponse]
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
    body: Ontology,

) -> AddOntologyResponse400Type1 | Error | AddOntologyResponse401Type1 | Error | AddOntologyResponse403Type1 | Error | AddOntologyResponse500Type1 | Error | OntologyResponse | None:
    """ add an ontology to catalog

     add an ontology to catalog

    Args:
        body (Ontology): An ontology: the entity and relationship types and their properties.
            Empty and unset fields are left out. Example: {'ont': 'LesMiserables', 'entityTypes':
            [{'eType': 'Person', 'name': 'Person', 'metadata': [], 'properties': ['id', 'firstName',
            'lastName', 'gender', 'birthDate', 'deathDate', 'name']}], 'relationshipTypes': [{'rType':
            'Know', 'name': 'Know', 'directional': True, 'ePairs': [{'eTypeA': 'Person', 'eTypeB':
            'Person'}], 'metadata': [], 'properties': ['id', 'startDate']}], 'properties': [{'pType':
            'id', 'name': 'id', 'type': 'string'}, {'pType': 'firstName', 'name': 'firstName', 'type':
            'string'}, {'pType': 'lastName', 'name': 'lastName', 'type': 'string'}, {'pType':
            'gender', 'name': 'gender', 'type': 'string'}, {'pType': 'birthDate', 'name': 'birthDate',
            'type': 'date'}, {'pType': 'startDate', 'name': 'startDate', 'type': 'date'}, {'pType':
            'deathDate', 'name': 'deathDate', 'type': 'string'}, {'pType': 'name', 'name': 'name',
            'type': 'string'}]}.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        AddOntologyResponse400Type1 | Error | AddOntologyResponse401Type1 | Error | AddOntologyResponse403Type1 | Error | AddOntologyResponse500Type1 | Error | OntologyResponse
     """


    return sync_detailed(
        client=client,
body=body,

    ).parsed

async def asyncio_detailed(
    *,
    client: AuthenticatedClient | Client,
    body: Ontology,

) -> Response[AddOntologyResponse400Type1 | Error | AddOntologyResponse401Type1 | Error | AddOntologyResponse403Type1 | Error | AddOntologyResponse500Type1 | Error | OntologyResponse]:
    """ add an ontology to catalog

     add an ontology to catalog

    Args:
        body (Ontology): An ontology: the entity and relationship types and their properties.
            Empty and unset fields are left out. Example: {'ont': 'LesMiserables', 'entityTypes':
            [{'eType': 'Person', 'name': 'Person', 'metadata': [], 'properties': ['id', 'firstName',
            'lastName', 'gender', 'birthDate', 'deathDate', 'name']}], 'relationshipTypes': [{'rType':
            'Know', 'name': 'Know', 'directional': True, 'ePairs': [{'eTypeA': 'Person', 'eTypeB':
            'Person'}], 'metadata': [], 'properties': ['id', 'startDate']}], 'properties': [{'pType':
            'id', 'name': 'id', 'type': 'string'}, {'pType': 'firstName', 'name': 'firstName', 'type':
            'string'}, {'pType': 'lastName', 'name': 'lastName', 'type': 'string'}, {'pType':
            'gender', 'name': 'gender', 'type': 'string'}, {'pType': 'birthDate', 'name': 'birthDate',
            'type': 'date'}, {'pType': 'startDate', 'name': 'startDate', 'type': 'date'}, {'pType':
            'deathDate', 'name': 'deathDate', 'type': 'string'}, {'pType': 'name', 'name': 'name',
            'type': 'string'}]}.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[AddOntologyResponse400Type1 | Error | AddOntologyResponse401Type1 | Error | AddOntologyResponse403Type1 | Error | AddOntologyResponse500Type1 | Error | OntologyResponse]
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
    body: Ontology,

) -> AddOntologyResponse400Type1 | Error | AddOntologyResponse401Type1 | Error | AddOntologyResponse403Type1 | Error | AddOntologyResponse500Type1 | Error | OntologyResponse | None:
    """ add an ontology to catalog

     add an ontology to catalog

    Args:
        body (Ontology): An ontology: the entity and relationship types and their properties.
            Empty and unset fields are left out. Example: {'ont': 'LesMiserables', 'entityTypes':
            [{'eType': 'Person', 'name': 'Person', 'metadata': [], 'properties': ['id', 'firstName',
            'lastName', 'gender', 'birthDate', 'deathDate', 'name']}], 'relationshipTypes': [{'rType':
            'Know', 'name': 'Know', 'directional': True, 'ePairs': [{'eTypeA': 'Person', 'eTypeB':
            'Person'}], 'metadata': [], 'properties': ['id', 'startDate']}], 'properties': [{'pType':
            'id', 'name': 'id', 'type': 'string'}, {'pType': 'firstName', 'name': 'firstName', 'type':
            'string'}, {'pType': 'lastName', 'name': 'lastName', 'type': 'string'}, {'pType':
            'gender', 'name': 'gender', 'type': 'string'}, {'pType': 'birthDate', 'name': 'birthDate',
            'type': 'date'}, {'pType': 'startDate', 'name': 'startDate', 'type': 'date'}, {'pType':
            'deathDate', 'name': 'deathDate', 'type': 'string'}, {'pType': 'name', 'name': 'name',
            'type': 'string'}]}.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        AddOntologyResponse400Type1 | Error | AddOntologyResponse401Type1 | Error | AddOntologyResponse403Type1 | Error | AddOntologyResponse500Type1 | Error | OntologyResponse
     """


    return (await asyncio_detailed(
        client=client,
body=body,

    )).parsed
