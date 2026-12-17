from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.delete_old_projections_response_400_type_1 import DeleteOldProjectionsResponse400Type1
from ...models.delete_old_projections_response_401_type_1 import DeleteOldProjectionsResponse401Type1
from ...models.delete_old_projections_response_403_type_1 import DeleteOldProjectionsResponse403Type1
from ...models.delete_old_projections_response_500_type_1 import DeleteOldProjectionsResponse500Type1
from ...models.error import Error
from ...types import UNSET, Unset
from typing import cast



def _get_kwargs(
    *,
    older_than: str,
    ontology: str | Unset = UNSET,

) -> dict[str, Any]:
    

    

    params: dict[str, Any] = {}

    params["olderThan"] = older_than

    params["ontology"] = ontology


    params = {k: v for k, v in params.items() if v is not UNSET and v is not None}


    _kwargs: dict[str, Any] = {
        "method": "delete",
        "url": "/projection",
        "params": params,
    }


    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Any | DeleteOldProjectionsResponse400Type1 | Error | DeleteOldProjectionsResponse401Type1 | Error | DeleteOldProjectionsResponse403Type1 | Error | DeleteOldProjectionsResponse500Type1 | Error | None:
    if response.status_code == 200:
        response_200 = cast(Any, None)
        return response_200

    if response.status_code == 400:
        def _parse_response_400(data: object) -> DeleteOldProjectionsResponse400Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_400_type_0 = Error.from_dict(data)



                return response_400_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_400_type_1 = DeleteOldProjectionsResponse400Type1.from_dict(data)



            return response_400_type_1

        response_400 = _parse_response_400(response.json())

        return response_400

    if response.status_code == 401:
        def _parse_response_401(data: object) -> DeleteOldProjectionsResponse401Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = DeleteOldProjectionsResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 403:
        def _parse_response_403(data: object) -> DeleteOldProjectionsResponse403Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_403_type_0 = Error.from_dict(data)



                return response_403_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_403_type_1 = DeleteOldProjectionsResponse403Type1.from_dict(data)



            return response_403_type_1

        response_403 = _parse_response_403(response.json())

        return response_403

    if response.status_code == 500:
        def _parse_response_500(data: object) -> DeleteOldProjectionsResponse500Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = DeleteOldProjectionsResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[Any | DeleteOldProjectionsResponse400Type1 | Error | DeleteOldProjectionsResponse401Type1 | Error | DeleteOldProjectionsResponse403Type1 | Error | DeleteOldProjectionsResponse500Type1 | Error]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    *,
    client: AuthenticatedClient | Client,
    older_than: str,
    ontology: str | Unset = UNSET,

) -> Response[Any | DeleteOldProjectionsResponse400Type1 | Error | DeleteOldProjectionsResponse401Type1 | Error | DeleteOldProjectionsResponse403Type1 | Error | DeleteOldProjectionsResponse500Type1 | Error]:
    """ Delete old saved (projected) results

     Deletes the saved rows of every query created more than `olderThan` ago, of one ontology or of all.
    Call it on a schedule to expire saved results. There is no way to delete everything without a
    duration.

    Args:
        older_than (str):
        ontology (str | Unset):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Any | DeleteOldProjectionsResponse400Type1 | Error | DeleteOldProjectionsResponse401Type1 | Error | DeleteOldProjectionsResponse403Type1 | Error | DeleteOldProjectionsResponse500Type1 | Error]
     """


    kwargs = _get_kwargs(
        older_than=older_than,
ontology=ontology,

    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)

def sync(
    *,
    client: AuthenticatedClient | Client,
    older_than: str,
    ontology: str | Unset = UNSET,

) -> Any | DeleteOldProjectionsResponse400Type1 | Error | DeleteOldProjectionsResponse401Type1 | Error | DeleteOldProjectionsResponse403Type1 | Error | DeleteOldProjectionsResponse500Type1 | Error | None:
    """ Delete old saved (projected) results

     Deletes the saved rows of every query created more than `olderThan` ago, of one ontology or of all.
    Call it on a schedule to expire saved results. There is no way to delete everything without a
    duration.

    Args:
        older_than (str):
        ontology (str | Unset):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Any | DeleteOldProjectionsResponse400Type1 | Error | DeleteOldProjectionsResponse401Type1 | Error | DeleteOldProjectionsResponse403Type1 | Error | DeleteOldProjectionsResponse500Type1 | Error
     """


    return sync_detailed(
        client=client,
older_than=older_than,
ontology=ontology,

    ).parsed

async def asyncio_detailed(
    *,
    client: AuthenticatedClient | Client,
    older_than: str,
    ontology: str | Unset = UNSET,

) -> Response[Any | DeleteOldProjectionsResponse400Type1 | Error | DeleteOldProjectionsResponse401Type1 | Error | DeleteOldProjectionsResponse403Type1 | Error | DeleteOldProjectionsResponse500Type1 | Error]:
    """ Delete old saved (projected) results

     Deletes the saved rows of every query created more than `olderThan` ago, of one ontology or of all.
    Call it on a schedule to expire saved results. There is no way to delete everything without a
    duration.

    Args:
        older_than (str):
        ontology (str | Unset):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Any | DeleteOldProjectionsResponse400Type1 | Error | DeleteOldProjectionsResponse401Type1 | Error | DeleteOldProjectionsResponse403Type1 | Error | DeleteOldProjectionsResponse500Type1 | Error]
     """


    kwargs = _get_kwargs(
        older_than=older_than,
ontology=ontology,

    )

    response = await client.get_async_httpx_client().request(
        **kwargs
    )

    return _build_response(client=client, response=response)

async def asyncio(
    *,
    client: AuthenticatedClient | Client,
    older_than: str,
    ontology: str | Unset = UNSET,

) -> Any | DeleteOldProjectionsResponse400Type1 | Error | DeleteOldProjectionsResponse401Type1 | Error | DeleteOldProjectionsResponse403Type1 | Error | DeleteOldProjectionsResponse500Type1 | Error | None:
    """ Delete old saved (projected) results

     Deletes the saved rows of every query created more than `olderThan` ago, of one ontology or of all.
    Call it on a schedule to expire saved results. There is no way to delete everything without a
    duration.

    Args:
        older_than (str):
        ontology (str | Unset):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Any | DeleteOldProjectionsResponse400Type1 | Error | DeleteOldProjectionsResponse401Type1 | Error | DeleteOldProjectionsResponse403Type1 | Error | DeleteOldProjectionsResponse500Type1 | Error
     """


    return (await asyncio_detailed(
        client=client,
older_than=older_than,
ontology=ontology,

    )).parsed
