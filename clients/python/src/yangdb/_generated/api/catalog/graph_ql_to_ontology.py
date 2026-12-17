from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.error import Error
from ...models.graph_ql_to_ontology_response_401_type_1 import GraphQlToOntologyResponse401Type1
from ...models.graph_ql_to_ontology_response_403_type_1 import GraphQlToOntologyResponse403Type1
from ...models.graph_ql_to_ontology_response_500_type_1 import GraphQlToOntologyResponse500Type1
from ...models.ontology import Ontology
from typing import cast



def _get_kwargs(
    id: str,
    *,
    body: Any,

) -> dict[str, Any]:
    headers: dict[str, Any] = {}


    

    

    _kwargs: dict[str, Any] = {
        "method": "post",
        "url": "/graphql/ontology/{id}".format(id=quote(str(id), safe=""),),
    }

    _kwargs["json"] = body

    headers["Content-Type"] = "application/json"

    _kwargs["headers"] = headers
    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Error | GraphQlToOntologyResponse401Type1 | Error | GraphQlToOntologyResponse403Type1 | Error | GraphQlToOntologyResponse500Type1 | Ontology | None:
    if response.status_code == 200:
        response_200 = Ontology.from_dict(response.json())



        return response_200

    if response.status_code == 401:
        def _parse_response_401(data: object) -> Error | GraphQlToOntologyResponse401Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = GraphQlToOntologyResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 403:
        def _parse_response_403(data: object) -> Error | GraphQlToOntologyResponse403Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_403_type_0 = Error.from_dict(data)



                return response_403_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_403_type_1 = GraphQlToOntologyResponse403Type1.from_dict(data)



            return response_403_type_1

        response_403 = _parse_response_403(response.json())

        return response_403

    if response.status_code == 500:
        def _parse_response_500(data: object) -> Error | GraphQlToOntologyResponse500Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = GraphQlToOntologyResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[Error | GraphQlToOntologyResponse401Type1 | Error | GraphQlToOntologyResponse403Type1 | Error | GraphQlToOntologyResponse500Type1 | Ontology]:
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
    body: Any,

) -> Response[Error | GraphQlToOntologyResponse401Type1 | Error | GraphQlToOntologyResponse403Type1 | Error | GraphQlToOntologyResponse500Type1 | Ontology]:
    """ graphQL IDL into Ontology

     Transform a graphQL IDL into V1 Ontology - see https://graphql.org/learn/schema/

    Args:
        id (str):
        body (Any):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Error | GraphQlToOntologyResponse401Type1 | Error | GraphQlToOntologyResponse403Type1 | Error | GraphQlToOntologyResponse500Type1 | Ontology]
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
    body: Any,

) -> Error | GraphQlToOntologyResponse401Type1 | Error | GraphQlToOntologyResponse403Type1 | Error | GraphQlToOntologyResponse500Type1 | Ontology | None:
    """ graphQL IDL into Ontology

     Transform a graphQL IDL into V1 Ontology - see https://graphql.org/learn/schema/

    Args:
        id (str):
        body (Any):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Error | GraphQlToOntologyResponse401Type1 | Error | GraphQlToOntologyResponse403Type1 | Error | GraphQlToOntologyResponse500Type1 | Ontology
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
    body: Any,

) -> Response[Error | GraphQlToOntologyResponse401Type1 | Error | GraphQlToOntologyResponse403Type1 | Error | GraphQlToOntologyResponse500Type1 | Ontology]:
    """ graphQL IDL into Ontology

     Transform a graphQL IDL into V1 Ontology - see https://graphql.org/learn/schema/

    Args:
        id (str):
        body (Any):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Error | GraphQlToOntologyResponse401Type1 | Error | GraphQlToOntologyResponse403Type1 | Error | GraphQlToOntologyResponse500Type1 | Ontology]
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
    body: Any,

) -> Error | GraphQlToOntologyResponse401Type1 | Error | GraphQlToOntologyResponse403Type1 | Error | GraphQlToOntologyResponse500Type1 | Ontology | None:
    """ graphQL IDL into Ontology

     Transform a graphQL IDL into V1 Ontology - see https://graphql.org/learn/schema/

    Args:
        id (str):
        body (Any):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Error | GraphQlToOntologyResponse401Type1 | Error | GraphQlToOntologyResponse403Type1 | Error | GraphQlToOntologyResponse500Type1 | Ontology
     """


    return (await asyncio_detailed(
        id=id,
client=client,
body=body,

    )).parsed
