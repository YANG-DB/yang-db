from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.aggregate_projection_response_400_type_1 import AggregateProjectionResponse400Type1
from ...models.aggregate_projection_response_401_type_1 import AggregateProjectionResponse401Type1
from ...models.aggregate_projection_response_404_type_1 import AggregateProjectionResponse404Type1
from ...models.aggregate_projection_response_500_type_1 import AggregateProjectionResponse500Type1
from ...models.error import Error
from ...types import UNSET, Unset
from typing import cast



def _get_kwargs(
    query_id: str,
    *,
    tag: str | Unset = UNSET,
    field: str | Unset = UNSET,
    size: int | Unset = UNSET,

) -> dict[str, Any]:
    

    

    params: dict[str, Any] = {}

    params["tag"] = tag

    params["field"] = field

    params["size"] = size


    params = {k: v for k, v in params.items() if v is not UNSET and v is not None}


    _kwargs: dict[str, Any] = {
        "method": "get",
        "url": "/query/{query_id}/projection/aggregate".format(query_id=quote(str(query_id), safe=""),),
        "params": params,
    }


    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> AggregateProjectionResponse400Type1 | Error | AggregateProjectionResponse401Type1 | Error | AggregateProjectionResponse404Type1 | Error | AggregateProjectionResponse500Type1 | Error | Any | None:
    if response.status_code == 200:
        response_200 = cast(Any, None)
        return response_200

    if response.status_code == 400:
        def _parse_response_400(data: object) -> AggregateProjectionResponse400Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_400_type_0 = Error.from_dict(data)



                return response_400_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_400_type_1 = AggregateProjectionResponse400Type1.from_dict(data)



            return response_400_type_1

        response_400 = _parse_response_400(response.json())

        return response_400

    if response.status_code == 401:
        def _parse_response_401(data: object) -> AggregateProjectionResponse401Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = AggregateProjectionResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 404:
        def _parse_response_404(data: object) -> AggregateProjectionResponse404Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_404_type_0 = Error.from_dict(data)



                return response_404_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_404_type_1 = AggregateProjectionResponse404Type1.from_dict(data)



            return response_404_type_1

        response_404 = _parse_response_404(response.json())

        return response_404

    if response.status_code == 500:
        def _parse_response_500(data: object) -> AggregateProjectionResponse500Type1 | Error:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = AggregateProjectionResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[AggregateProjectionResponse400Type1 | Error | AggregateProjectionResponse401Type1 | Error | AggregateProjectionResponse404Type1 | Error | AggregateProjectionResponse500Type1 | Error | Any]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    query_id: str,
    *,
    client: AuthenticatedClient | Client,
    tag: str | Unset = UNSET,
    field: str | Unset = UNSET,
    size: int | Unset = UNSET,

) -> Response[AggregateProjectionResponse400Type1 | Error | AggregateProjectionResponse401Type1 | Error | AggregateProjectionResponse404Type1 | Error | AggregateProjectionResponse500Type1 | Error | Any]:
    """ Aggregate a query's saved (projected) results

     Summarises the rows a query saved with `cursorType=projection`, inside OpenSearch: one group per tag
    and element type, with `rows` (saved rows the tag appears in) and `distinct` (different elements it
    matched). With `field`, `values` lists the field's most frequent values (each with rows and distinct
    elements) and a numeric field gets `stats` (count, min, max, avg, sum).

    Args:
        query_id (str):
        tag (str | Unset):
        field (str | Unset):
        size (int | Unset):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[AggregateProjectionResponse400Type1 | Error | AggregateProjectionResponse401Type1 | Error | AggregateProjectionResponse404Type1 | Error | AggregateProjectionResponse500Type1 | Error | Any]
     """


    kwargs = _get_kwargs(
        query_id=query_id,
tag=tag,
field=field,
size=size,

    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)

def sync(
    query_id: str,
    *,
    client: AuthenticatedClient | Client,
    tag: str | Unset = UNSET,
    field: str | Unset = UNSET,
    size: int | Unset = UNSET,

) -> AggregateProjectionResponse400Type1 | Error | AggregateProjectionResponse401Type1 | Error | AggregateProjectionResponse404Type1 | Error | AggregateProjectionResponse500Type1 | Error | Any | None:
    """ Aggregate a query's saved (projected) results

     Summarises the rows a query saved with `cursorType=projection`, inside OpenSearch: one group per tag
    and element type, with `rows` (saved rows the tag appears in) and `distinct` (different elements it
    matched). With `field`, `values` lists the field's most frequent values (each with rows and distinct
    elements) and a numeric field gets `stats` (count, min, max, avg, sum).

    Args:
        query_id (str):
        tag (str | Unset):
        field (str | Unset):
        size (int | Unset):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        AggregateProjectionResponse400Type1 | Error | AggregateProjectionResponse401Type1 | Error | AggregateProjectionResponse404Type1 | Error | AggregateProjectionResponse500Type1 | Error | Any
     """


    return sync_detailed(
        query_id=query_id,
client=client,
tag=tag,
field=field,
size=size,

    ).parsed

async def asyncio_detailed(
    query_id: str,
    *,
    client: AuthenticatedClient | Client,
    tag: str | Unset = UNSET,
    field: str | Unset = UNSET,
    size: int | Unset = UNSET,

) -> Response[AggregateProjectionResponse400Type1 | Error | AggregateProjectionResponse401Type1 | Error | AggregateProjectionResponse404Type1 | Error | AggregateProjectionResponse500Type1 | Error | Any]:
    """ Aggregate a query's saved (projected) results

     Summarises the rows a query saved with `cursorType=projection`, inside OpenSearch: one group per tag
    and element type, with `rows` (saved rows the tag appears in) and `distinct` (different elements it
    matched). With `field`, `values` lists the field's most frequent values (each with rows and distinct
    elements) and a numeric field gets `stats` (count, min, max, avg, sum).

    Args:
        query_id (str):
        tag (str | Unset):
        field (str | Unset):
        size (int | Unset):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[AggregateProjectionResponse400Type1 | Error | AggregateProjectionResponse401Type1 | Error | AggregateProjectionResponse404Type1 | Error | AggregateProjectionResponse500Type1 | Error | Any]
     """


    kwargs = _get_kwargs(
        query_id=query_id,
tag=tag,
field=field,
size=size,

    )

    response = await client.get_async_httpx_client().request(
        **kwargs
    )

    return _build_response(client=client, response=response)

async def asyncio(
    query_id: str,
    *,
    client: AuthenticatedClient | Client,
    tag: str | Unset = UNSET,
    field: str | Unset = UNSET,
    size: int | Unset = UNSET,

) -> AggregateProjectionResponse400Type1 | Error | AggregateProjectionResponse401Type1 | Error | AggregateProjectionResponse404Type1 | Error | AggregateProjectionResponse500Type1 | Error | Any | None:
    """ Aggregate a query's saved (projected) results

     Summarises the rows a query saved with `cursorType=projection`, inside OpenSearch: one group per tag
    and element type, with `rows` (saved rows the tag appears in) and `distinct` (different elements it
    matched). With `field`, `values` lists the field's most frequent values (each with rows and distinct
    elements) and a numeric field gets `stats` (count, min, max, avg, sum).

    Args:
        query_id (str):
        tag (str | Unset):
        field (str | Unset):
        size (int | Unset):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        AggregateProjectionResponse400Type1 | Error | AggregateProjectionResponse401Type1 | Error | AggregateProjectionResponse404Type1 | Error | AggregateProjectionResponse500Type1 | Error | Any
     """


    return (await asyncio_detailed(
        query_id=query_id,
client=client,
tag=tag,
field=field,
size=size,

    )).parsed
