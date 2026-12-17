from http import HTTPStatus
from typing import Any, cast
from urllib.parse import quote

import httpx2

from ...client import AuthenticatedClient, Client
from ...types import Response, UNSET
from ... import errors

from ...models.error import Error
from ...models.logical_graph import LogicalGraph
from ...models.post_load_ontology_id_graph_load_response_401_type_1 import PostLoadOntologyIdGraphLoadResponse401Type1
from ...models.post_load_ontology_id_graph_load_response_403_type_1 import PostLoadOntologyIdGraphLoadResponse403Type1
from ...models.post_load_ontology_id_graph_load_response_404_type_1 import PostLoadOntologyIdGraphLoadResponse404Type1
from ...models.post_load_ontology_id_graph_load_response_500_type_1 import PostLoadOntologyIdGraphLoadResponse500Type1
from typing import cast



def _get_kwargs(
    id: str,
    *,
    body: LogicalGraph,
    directive: str,

) -> dict[str, Any]:
    headers: dict[str, Any] = {}


    

    params: dict[str, Any] = {}

    params["directive"] = directive


    params = {k: v for k, v in params.items() if v is not UNSET and v is not None}


    _kwargs: dict[str, Any] = {
        "method": "post",
        "url": "/load/ontology/{id}/graph/load".format(id=quote(str(id), safe=""),),
        "params": params,
    }

    _kwargs["json"] = body.to_dict()

    headers["Content-Type"] = "application/json"

    _kwargs["headers"] = headers
    return _kwargs



def _parse_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Any | Error | PostLoadOntologyIdGraphLoadResponse401Type1 | Error | PostLoadOntologyIdGraphLoadResponse403Type1 | Error | PostLoadOntologyIdGraphLoadResponse404Type1 | Error | PostLoadOntologyIdGraphLoadResponse500Type1 | None:
    if response.status_code == 200:
        response_200 = cast(Any, None)
        return response_200

    if response.status_code == 401:
        def _parse_response_401(data: object) -> Error | PostLoadOntologyIdGraphLoadResponse401Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_401_type_0 = Error.from_dict(data)



                return response_401_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_401_type_1 = PostLoadOntologyIdGraphLoadResponse401Type1.from_dict(data)



            return response_401_type_1

        response_401 = _parse_response_401(response.json())

        return response_401

    if response.status_code == 403:
        def _parse_response_403(data: object) -> Error | PostLoadOntologyIdGraphLoadResponse403Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_403_type_0 = Error.from_dict(data)



                return response_403_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_403_type_1 = PostLoadOntologyIdGraphLoadResponse403Type1.from_dict(data)



            return response_403_type_1

        response_403 = _parse_response_403(response.json())

        return response_403

    if response.status_code == 404:
        def _parse_response_404(data: object) -> Error | PostLoadOntologyIdGraphLoadResponse404Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_404_type_0 = Error.from_dict(data)



                return response_404_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_404_type_1 = PostLoadOntologyIdGraphLoadResponse404Type1.from_dict(data)



            return response_404_type_1

        response_404 = _parse_response_404(response.json())

        return response_404

    if response.status_code == 500:
        def _parse_response_500(data: object) -> Error | PostLoadOntologyIdGraphLoadResponse500Type1:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_500_type_0 = Error.from_dict(data)



                return response_500_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_500_type_1 = PostLoadOntologyIdGraphLoadResponse500Type1.from_dict(data)



            return response_500_type_1

        response_500 = _parse_response_500(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(*, client: AuthenticatedClient | Client, response: httpx2.Response) -> Response[Any | Error | PostLoadOntologyIdGraphLoadResponse401Type1 | Error | PostLoadOntologyIdGraphLoadResponse403Type1 | Error | PostLoadOntologyIdGraphLoadResponse404Type1 | Error | PostLoadOntologyIdGraphLoadResponse500Type1]:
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
    body: LogicalGraph,
    directive: str,

) -> Response[Any | Error | PostLoadOntologyIdGraphLoadResponse401Type1 | Error | PostLoadOntologyIdGraphLoadResponse403Type1 | Error | PostLoadOntologyIdGraphLoadResponse404Type1 | Error | PostLoadOntologyIdGraphLoadResponse500Type1]:
    """ Load Logical graph into DB according to specific ontology Transformer (see /catalog/ontology)

     Load Logical graph into DB according to specific ontology Transformer

    Args:
        id (str):
        directive (str):
        body (LogicalGraph):  Example: {'nodes': [{'metadata': {'group': 1}, 'id': 'Myriel',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Myriel', 'age': 43}},
            {'metadata': {'group': 1}, 'id': 'Napoleon', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Napoleon', 'age': 68}}, {'metadata': {'group': 1}, 'id':
            'Mlle.Baptistine', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Mlle.Baptistine', 'age': 21}}, {'metadata': {'group': 1}, 'id': 'Mme.Magloire', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Mme.Magloire', 'age': 13}},
            {'metadata': {'group': 1}, 'id': 'CountessdeLo', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'CountessdeLo', 'age': 32}}, {'metadata': {'group': 1}, 'id':
            'Geborand', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Geborand',
            'age': 73}}, {'metadata': {'group': 1}, 'id': 'Champtercier', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Champtercier', 'age': 51}}, {'metadata': {'group': 1},
            'id': 'Cravatte', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Cravatte',
            'age': 23}}, {'metadata': {'group': 1}, 'id': 'Count', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Count', 'age': 58}}, {'metadata': {'group': 1}, 'id':
            'OldMan', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'OldMan', 'age':
            70}}, {'metadata': {'group': 2}, 'id': 'Labarre', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Labarre', 'age': 27}}, {'metadata': {'group': 2}, 'id': 'Valjean',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Valjean', 'age': 25}},
            {'metadata': {'group': 3}, 'id': 'Marguerite', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Marguerite', 'age': 40}}, {'metadata': {'group': 2}, 'id':
            'Mme.deR', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Mme.deR', 'age':
            9}}, {'metadata': {'group': 2}, 'id': 'Isabeau', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Isabeau', 'age': 10}}, {'metadata': {'group': 2}, 'id': 'Gervais',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Gervais', 'age': 36}},
            {'metadata': {'group': 3}, 'id': 'Tholomyes', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Tholomyes', 'age': 42}}, {'metadata': {'group': 3}, 'id':
            'Listolier', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Listolier',
            'age': 31}}, {'metadata': {'group': 3}, 'id': 'Fameuil', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Fameuil', 'age': 30}}, {'metadata': {'group': 3}, 'id':
            'Blacheville', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Blacheville',
            'age': 27}}, {'metadata': {'group': 3}, 'id': 'Favourite', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Favourite', 'age': 20}}, {'metadata': {'group': 3},
            'id': 'Dahlia', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Dahlia',
            'age': 19}}, {'metadata': {'group': 3}, 'id': 'Zephine', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Zephine', 'age': 17}}, {'metadata': {'group': 3}, 'id':
            'Fantine', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Fantine', 'age':
            16}}, {'metadata': {'group': 4}, 'id': 'Mme.Thenardier', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Mme.Thenardier', 'age': 37}}, {'metadata': {'group':
            4}, 'id': 'Thenardier', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Thenardier', 'age': 19}}, {'metadata': {'group': 5}, 'id': 'Cosette', 'label': 'Person',
            'type': 'logical', 'properties': {'name': 'Cosette', 'age': 24}}, {'metadata': {'group':
            4}, 'id': 'Javert', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Javert',
            'age': 31}}, {'metadata': {'group': 0}, 'id': 'Fauchelevent', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Fauchelevent', 'age': 38}}, {'metadata': {'group': 2},
            'id': 'Bamatabois', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Bamatabois', 'age': 21}}, {'metadata': {'group': 3}, 'id': 'Perpetue', 'label': 'Person',
            'type': 'logical', 'properties': {'name': 'Perpetue', 'age': 29}}, {'metadata': {'group':
            2}, 'id': 'Simplice', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Simplice', 'age': 19}}, {'metadata': {'group': 2}, 'id': 'Scaufflaire', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Scaufflaire', 'age': 19}},
            {'metadata': {'group': 2}, 'id': 'Woman1', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Woman1', 'age': 20}}, {'metadata': {'group': 2}, 'id': 'Judge',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Judge', 'age': 39}},
            {'metadata': {'group': 2}, 'id': 'Champmathieu', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Champmathieu', 'age': 45}}, {'metadata': {'group': 2}, 'id':
            'Brevet', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Brevet', 'age':
            35}}, {'metadata': {'group': 2}, 'id': 'Chenildieu', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Chenildieu', 'age': 30}}, {'metadata': {'group': 2}, 'id':
            'Cochepaille', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Cochepaille',
            'age': 32}}, {'metadata': {'group': 4}, 'id': 'Pontmercy', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Pontmercy', 'age': 22}}, {'metadata': {'group': 6},
            'id': 'Boulatruelle', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Boulatruelle', 'age': 21}}, {'metadata': {'group': 4}, 'id': 'Eponine', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Eponine', 'age': 20}}, {'metadata':
            {'group': 4}, 'id': 'Anzelma', 'label': 'Person', 'type': 'logical', 'properties':
            {'name': 'Anzelma', 'age': 190}}, {'metadata': {'group': 5}, 'id': 'Woman2', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Woman2', 'age': 18}}, {'metadata':
            {'group': 0}, 'id': 'MotherInnocent', 'label': 'Person', 'type': 'logical', 'properties':
            {'name': 'MotherInnocent', 'age': 28}}, {'metadata': {'group': 0}, 'id': 'Gribier',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Gribier', 'age': 41}},
            {'metadata': {'group': 7}, 'id': 'Jondrette', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Jondrette', 'age': 45}}, {'metadata': {'group': 7}, 'id':
            'Mme.Burgon', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Mme.Burgon',
            'age': 43}}, {'metadata': {'group': 8}, 'id': 'Gavroche', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Gavroche', 'age': 23}}, {'metadata': {'group': 5},
            'id': 'Gillenormand', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Gillenormand', 'age': 23}}, {'metadata': {'group': 5}, 'id': 'Magnon', 'label': 'Person',
            'type': 'logical', 'properties': {'name': 'Magnon', 'age': 36}}, {'metadata': {'group':
            5}, 'id': 'Mlle.Gillenormand', 'label': 'Person', 'type': 'logical', 'properties':
            {'name': 'Mlle.Gillenormand', 'age': 37}}, {'metadata': {'group': 5}, 'id':
            'Mme.Pontmercy', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Mme.Pontmercy', 'age': 38}}, {'metadata': {'group': 5}, 'id': 'Mlle.Vaubois', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Mlle.Vaubois', 'age': 28}},
            {'metadata': {'group': 5}, 'id': 'Lt.Gillenormand', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Lt.Gillenormand', 'age': 24}}, {'metadata': {'group': 8}, 'id':
            'Marius', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Marius', 'age':
            22}}, {'metadata': {'group': 5}, 'id': 'BaronessT', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'BaronessT', 'age': 12}}, {'metadata': {'group': 8}, 'id':
            'Mabeuf', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Mabeuf', 'age':
            11}}, {'metadata': {'group': 8}, 'id': 'Enjolras', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Enjolras', 'age': 10}}, {'metadata': {'group': 8}, 'id':
            'Combeferre', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Combeferre',
            'age': 9}}, {'metadata': {'group': 8}, 'id': 'Prouvaire', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Prouvaire', 'age': 8}}, {'metadata': {'group': 8},
            'id': 'Feuilly', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Feuilly',
            'age': 7}}, {'metadata': {'group': 8}, 'id': 'Courfeyrac', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Courfeyrac', 'age': 6}}, {'metadata': {'group': 8},
            'id': 'Bahorel', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Bahorel',
            'age': 18}}, {'metadata': {'group': 8}, 'id': 'Bossuet', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Bossuet', 'age': 17}}, {'metadata': {'group': 8}, 'id':
            'Joly', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Joly', 'age': 16}},
            {'metadata': {'group': 8}, 'id': 'Grantaire', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Grantaire', 'age': 15}}, {'metadata': {'group': 9}, 'id':
            'MotherPlutarch', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'MotherPlutarch', 'age': 25}}, {'metadata': {'group': 4}, 'id': 'Gueulemer', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Gueulemer', 'age': 27}}, {'metadata':
            {'group': 4}, 'id': 'Babet', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Babet', 'age': 29}}, {'metadata': {'group': 4}, 'id': 'Claquesous', 'label': 'Person',
            'type': 'logical', 'properties': {'name': 'Claquesous', 'age': 30}}, {'metadata':
            {'group': 4}, 'id': 'Montparnasse', 'label': 'Person', 'type': 'logical', 'properties':
            {'name': 'Montparnasse', 'age': 60}}, {'metadata': {'group': 5}, 'id': 'Toussaint',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Toussaint', 'age': 68}},
            {'metadata': {'group': 10}, 'id': 'Child1', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Child1', 'age': 8}}, {'metadata': {'group': 10}, 'id': 'Child2',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Child2', 'age': 8}},
            {'metadata': {'group': 4}, 'id': 'Brujon', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Brujon', 'age': 28}}, {'metadata': {'group': 8}, 'id':
            'Mme.Hucheloup', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Mme.Hucheloup', 'age': 78}}], 'edges': [{'type': 'logicalRel', 'label': 'Know', 'source':
            'Napoleon', 'target': 'Myriel', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Mlle.Baptistine', 'target': 'Myriel', 'metadata': {'value': 8}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Mme.Magloire', 'target': 'Myriel',
            'metadata': {'value': 10}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mme.Magloire', 'target': 'Mlle.Baptistine', 'metadata': {'value': 6}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'CountessdeLo', 'target': 'Myriel', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Geborand', 'target':
            'Myriel', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Champtercier', 'target': 'Myriel', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Cravatte', 'target': 'Myriel', 'metadata': {'value': 1}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Count', 'target': 'Myriel', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'OldMan', 'target':
            'Myriel', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Valjean', 'target': 'Labarre', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Valjean', 'target': 'Mme.Magloire', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Valjean', 'target': 'Mlle.Baptistine',
            'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Valjean',
            'target': 'Myriel', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Marguerite', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Mme.deR', 'target': 'Valjean', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Isabeau', 'target':
            'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Gervais', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Listolier', 'target': 'Tholomyes', 'metadata': {'value': 4}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Fameuil', 'target': 'Tholomyes', 'metadata':
            {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Fameuil', 'target':
            'Listolier', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Blacheville', 'target': 'Tholomyes', 'metadata': {'value': 4}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Blacheville', 'target': 'Listolier', 'metadata': {'value':
            4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Blacheville', 'target': 'Fameuil',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Favourite',
            'target': 'Tholomyes', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Favourite', 'target': 'Listolier', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Favourite', 'target': 'Fameuil', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Favourite', 'target':
            'Blacheville', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Dahlia', 'target': 'Tholomyes', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Dahlia', 'target': 'Listolier', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Dahlia', 'target':
            'Fameuil', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Dahlia', 'target': 'Blacheville', 'metadata': {'value': 3}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Dahlia', 'target': 'Favourite', 'metadata': {'value': 5}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Zephine', 'target': 'Tholomyes',
            'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Zephine',
            'target': 'Listolier', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Zephine', 'target': 'Fameuil', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Zephine', 'target': 'Blacheville', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Zephine', 'target':
            'Favourite', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Zephine', 'target': 'Dahlia', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Fantine', 'target': 'Tholomyes', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Fantine', 'target': 'Listolier', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Fantine', 'target':
            'Fameuil', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Fantine', 'target': 'Blacheville', 'metadata': {'value': 3}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Fantine', 'target': 'Favourite', 'metadata': {'value': 4}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Fantine', 'target': 'Dahlia',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Fantine',
            'target': 'Zephine', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Fantine', 'target': 'Marguerite', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Fantine', 'target': 'Valjean', 'metadata':
            {'value': 9}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Mme.Thenardier',
            'target': 'Fantine', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Mme.Thenardier', 'target': 'Valjean', 'metadata': {'value': 7}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Thenardier', 'target': 'Mme.Thenardier',
            'metadata': {'value': 13}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Thenardier', 'target': 'Fantine', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Thenardier', 'target': 'Valjean', 'metadata': {'value': 12}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Cosette', 'target': 'Mme.Thenardier',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Cosette',
            'target': 'Valjean', 'metadata': {'value': 31}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Cosette', 'target': 'Tholomyes', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Cosette', 'target': 'Thenardier', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Javert', 'target':
            'Valjean', 'metadata': {'value': 17}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Javert', 'target': 'Fantine', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Javert', 'target': 'Thenardier', 'metadata': {'value': 5}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Javert', 'target': 'Mme.Thenardier', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Javert', 'target':
            'Cosette', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Fauchelevent', 'target': 'Valjean', 'metadata': {'value': 8}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Fauchelevent', 'target': 'Javert', 'metadata': {'value': 1}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Bamatabois', 'target': 'Fantine',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bamatabois',
            'target': 'Javert', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Bamatabois', 'target': 'Valjean', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Perpetue', 'target': 'Fantine', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Simplice', 'target':
            'Perpetue', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Simplice', 'target': 'Valjean', 'metadata': {'value': 3}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Simplice', 'target': 'Fantine', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Simplice', 'target': 'Javert',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Scaufflaire', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Woman1', 'target': 'Valjean', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Woman1', 'target': 'Javert',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Judge',
            'target': 'Valjean', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Judge', 'target': 'Bamatabois', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Champmathieu', 'target': 'Valjean', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Champmathieu', 'target':
            'Judge', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Champmathieu', 'target': 'Bamatabois', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Brevet', 'target': 'Judge', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Brevet', 'target': 'Champmathieu',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Brevet',
            'target': 'Valjean', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Brevet', 'target': 'Bamatabois', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Chenildieu', 'target': 'Judge', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Chenildieu', 'target':
            'Champmathieu', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Chenildieu', 'target': 'Brevet', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Chenildieu', 'target': 'Valjean', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Chenildieu', 'target':
            'Bamatabois', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Cochepaille', 'target': 'Judge', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Cochepaille', 'target': 'Champmathieu', 'metadata': {'value':
            2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Cochepaille', 'target': 'Brevet',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Cochepaille', 'target': 'Chenildieu', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Cochepaille', 'target': 'Valjean', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Cochepaille', 'target': 'Bamatabois',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Pontmercy',
            'target': 'Thenardier', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Boulatruelle', 'target': 'Thenardier', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Eponine', 'target': 'Mme.Thenardier',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Eponine',
            'target': 'Thenardier', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Anzelma', 'target': 'Eponine', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Anzelma', 'target': 'Thenardier', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Anzelma', 'target':
            'Mme.Thenardier', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Woman2', 'target': 'Valjean', 'metadata': {'value': 3}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Woman2', 'target': 'Cosette', 'metadata': {'value': 1}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Woman2', 'target': 'Javert',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'MotherInnocent', 'target': 'Fauchelevent', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'MotherInnocent', 'target': 'Valjean',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gribier',
            'target': 'Fauchelevent', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Mme.Burgon', 'target': 'Jondrette', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Gavroche', 'target': 'Mme.Burgon', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gavroche', 'target':
            'Thenardier', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Gavroche', 'target': 'Javert', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Gavroche', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Gillenormand', 'target': 'Cosette', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gillenormand', 'target':
            'Valjean', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Magnon', 'target': 'Gillenormand', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Magnon', 'target': 'Mme.Thenardier', 'metadata': {'value':
            1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Mlle.Gillenormand', 'target':
            'Gillenormand', 'metadata': {'value': 9}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Mlle.Gillenormand', 'target': 'Cosette', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Mlle.Gillenormand', 'target': 'Valjean',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mme.Pontmercy', 'target': 'Mlle.Gillenormand', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Mme.Pontmercy', 'target': 'Pontmercy',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mlle.Vaubois', 'target': 'Mlle.Gillenormand', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Lt.Gillenormand', 'target': 'Mlle.Gillenormand',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Lt.Gillenormand', 'target': 'Gillenormand', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Lt.Gillenormand', 'target': 'Cosette',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Marius',
            'target': 'Mlle.Gillenormand', 'metadata': {'value': 6}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Marius', 'target': 'Gillenormand', 'metadata': {'value': 12}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Marius', 'target': 'Pontmercy', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Marius', 'target':
            'Lt.Gillenormand', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Marius', 'target': 'Cosette', 'metadata': {'value': 21}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Marius', 'target': 'Valjean', 'metadata':
            {'value': 19}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Marius', 'target':
            'Tholomyes', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Marius', 'target': 'Thenardier', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Marius', 'target': 'Eponine', 'metadata': {'value': 5}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Marius', 'target': 'Gavroche',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'BaronessT',
            'target': 'Gillenormand', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'BaronessT', 'target': 'Marius', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Mabeuf', 'target': 'Marius', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Mabeuf', 'target':
            'Eponine', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mabeuf', 'target': 'Gavroche', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Enjolras', 'target': 'Marius', 'metadata': {'value': 7}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Enjolras', 'target': 'Gavroche', 'metadata':
            {'value': 7}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Enjolras', 'target':
            'Javert', 'metadata': {'value': 6}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Enjolras', 'target': 'Mabeuf', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Enjolras', 'target': 'Valjean', 'metadata': {'value': 4}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Combeferre', 'target': 'Enjolras', 'metadata':
            {'value': 15}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Combeferre', 'target':
            'Marius', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Combeferre', 'target': 'Gavroche', 'metadata': {'value': 6}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Combeferre', 'target': 'Mabeuf', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Prouvaire', 'target': 'Gavroche',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Prouvaire',
            'target': 'Enjolras', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Prouvaire', 'target': 'Combeferre', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Feuilly', 'target': 'Gavroche', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Feuilly', 'target':
            'Enjolras', 'metadata': {'value': 6}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Feuilly', 'target': 'Prouvaire', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Feuilly', 'target': 'Combeferre', 'metadata': {'value': 5}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Feuilly', 'target': 'Mabeuf',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Feuilly',
            'target': 'Marius', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Courfeyrac', 'target': 'Marius', 'metadata': {'value': 9}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Courfeyrac', 'target': 'Enjolras', 'metadata':
            {'value': 17}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Courfeyrac', 'target':
            'Combeferre', 'metadata': {'value': 13}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Courfeyrac', 'target': 'Gavroche', 'metadata': {'value': 7}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Courfeyrac', 'target': 'Mabeuf', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Courfeyrac', 'target':
            'Eponine', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Courfeyrac', 'target': 'Feuilly', 'metadata': {'value': 6}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Courfeyrac', 'target': 'Prouvaire', 'metadata': {'value': 3}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Bahorel', 'target': 'Combeferre',
            'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bahorel',
            'target': 'Gavroche', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Bahorel', 'target': 'Courfeyrac', 'metadata': {'value': 6}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Bahorel', 'target': 'Mabeuf', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bahorel', 'target':
            'Enjolras', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Bahorel', 'target': 'Feuilly', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Bahorel', 'target': 'Prouvaire', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Bahorel', 'target': 'Marius', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bossuet', 'target':
            'Marius', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Bossuet', 'target': 'Courfeyrac', 'metadata': {'value': 12}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Bossuet', 'target': 'Gavroche', 'metadata': {'value': 5}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Bossuet', 'target': 'Bahorel',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bossuet',
            'target': 'Enjolras', 'metadata': {'value': 10}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Bossuet', 'target': 'Feuilly', 'metadata': {'value': 6}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Bossuet', 'target': 'Prouvaire', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bossuet', 'target':
            'Combeferre', 'metadata': {'value': 9}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Bossuet', 'target': 'Mabeuf', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Bossuet', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Joly', 'target': 'Bahorel', 'metadata':
            {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Joly', 'target':
            'Bossuet', 'metadata': {'value': 7}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Joly', 'target': 'Gavroche', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Joly', 'target': 'Courfeyrac', 'metadata': {'value': 5}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Joly', 'target': 'Enjolras', 'metadata':
            {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Joly', 'target':
            'Feuilly', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Joly', 'target': 'Prouvaire', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Joly', 'target': 'Combeferre', 'metadata': {'value': 5}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Joly', 'target': 'Mabeuf', 'metadata': {'value':
            1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Joly', 'target': 'Marius',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Grantaire',
            'target': 'Bossuet', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Grantaire', 'target': 'Enjolras', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Grantaire', 'target': 'Combeferre', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Grantaire', 'target':
            'Courfeyrac', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Grantaire', 'target': 'Joly', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Grantaire', 'target': 'Gavroche', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Grantaire', 'target': 'Bahorel', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Grantaire', 'target':
            'Feuilly', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Grantaire', 'target': 'Prouvaire', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'MotherPlutarch', 'target': 'Mabeuf', 'metadata': {'value':
            3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gueulemer', 'target':
            'Thenardier', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Gueulemer', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Gueulemer', 'target': 'Mme.Thenardier', 'metadata': {'value':
            1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gueulemer', 'target': 'Javert',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gueulemer',
            'target': 'Gavroche', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Gueulemer', 'target': 'Eponine', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Babet', 'target': 'Thenardier', 'metadata':
            {'value': 6}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Babet', 'target':
            'Gueulemer', 'metadata': {'value': 6}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Babet', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Babet', 'target': 'Mme.Thenardier', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Babet', 'target': 'Javert', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Babet', 'target':
            'Gavroche', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Babet', 'target': 'Eponine', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Claquesous', 'target': 'Thenardier', 'metadata': {'value': 4}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Claquesous', 'target': 'Babet',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Claquesous',
            'target': 'Gueulemer', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Claquesous', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Claquesous', 'target': 'Mme.Thenardier',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Claquesous',
            'target': 'Javert', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Claquesous', 'target': 'Eponine', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Claquesous', 'target': 'Enjolras', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Montparnasse', 'target':
            'Javert', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Montparnasse', 'target': 'Babet', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Montparnasse', 'target': 'Gueulemer', 'metadata': {'value':
            2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Montparnasse', 'target':
            'Claquesous', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Montparnasse', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Montparnasse', 'target': 'Gavroche', 'metadata': {'value':
            1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Montparnasse', 'target':
            'Eponine', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Montparnasse', 'target': 'Thenardier', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Toussaint', 'target': 'Cosette', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Toussaint', 'target': 'Javert',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Toussaint',
            'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Child1', 'target': 'Gavroche', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Child2', 'target': 'Gavroche', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Child2', 'target':
            'Child1', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Brujon', 'target': 'Babet', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Brujon', 'target': 'Gueulemer', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Brujon', 'target': 'Thenardier', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Brujon', 'target':
            'Gavroche', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Brujon', 'target': 'Eponine', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Brujon', 'target': 'Claquesous', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Brujon', 'target': 'Montparnasse', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Mme.Hucheloup',
            'target': 'Bossuet', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Mme.Hucheloup', 'target': 'Joly', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Mme.Hucheloup', 'target': 'Grantaire',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mme.Hucheloup', 'target': 'Bahorel', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Mme.Hucheloup', 'target': 'Courfeyrac', 'metadata': {'value':
            1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Mme.Hucheloup', 'target':
            'Gavroche', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mme.Hucheloup', 'target': 'Enjolras', 'metadata': {'value': 1}}]}.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Any | Error | PostLoadOntologyIdGraphLoadResponse401Type1 | Error | PostLoadOntologyIdGraphLoadResponse403Type1 | Error | PostLoadOntologyIdGraphLoadResponse404Type1 | Error | PostLoadOntologyIdGraphLoadResponse500Type1]
     """


    kwargs = _get_kwargs(
        id=id,
body=body,
directive=directive,

    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)

def sync(
    id: str,
    *,
    client: AuthenticatedClient | Client,
    body: LogicalGraph,
    directive: str,

) -> Any | Error | PostLoadOntologyIdGraphLoadResponse401Type1 | Error | PostLoadOntologyIdGraphLoadResponse403Type1 | Error | PostLoadOntologyIdGraphLoadResponse404Type1 | Error | PostLoadOntologyIdGraphLoadResponse500Type1 | None:
    """ Load Logical graph into DB according to specific ontology Transformer (see /catalog/ontology)

     Load Logical graph into DB according to specific ontology Transformer

    Args:
        id (str):
        directive (str):
        body (LogicalGraph):  Example: {'nodes': [{'metadata': {'group': 1}, 'id': 'Myriel',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Myriel', 'age': 43}},
            {'metadata': {'group': 1}, 'id': 'Napoleon', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Napoleon', 'age': 68}}, {'metadata': {'group': 1}, 'id':
            'Mlle.Baptistine', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Mlle.Baptistine', 'age': 21}}, {'metadata': {'group': 1}, 'id': 'Mme.Magloire', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Mme.Magloire', 'age': 13}},
            {'metadata': {'group': 1}, 'id': 'CountessdeLo', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'CountessdeLo', 'age': 32}}, {'metadata': {'group': 1}, 'id':
            'Geborand', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Geborand',
            'age': 73}}, {'metadata': {'group': 1}, 'id': 'Champtercier', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Champtercier', 'age': 51}}, {'metadata': {'group': 1},
            'id': 'Cravatte', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Cravatte',
            'age': 23}}, {'metadata': {'group': 1}, 'id': 'Count', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Count', 'age': 58}}, {'metadata': {'group': 1}, 'id':
            'OldMan', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'OldMan', 'age':
            70}}, {'metadata': {'group': 2}, 'id': 'Labarre', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Labarre', 'age': 27}}, {'metadata': {'group': 2}, 'id': 'Valjean',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Valjean', 'age': 25}},
            {'metadata': {'group': 3}, 'id': 'Marguerite', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Marguerite', 'age': 40}}, {'metadata': {'group': 2}, 'id':
            'Mme.deR', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Mme.deR', 'age':
            9}}, {'metadata': {'group': 2}, 'id': 'Isabeau', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Isabeau', 'age': 10}}, {'metadata': {'group': 2}, 'id': 'Gervais',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Gervais', 'age': 36}},
            {'metadata': {'group': 3}, 'id': 'Tholomyes', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Tholomyes', 'age': 42}}, {'metadata': {'group': 3}, 'id':
            'Listolier', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Listolier',
            'age': 31}}, {'metadata': {'group': 3}, 'id': 'Fameuil', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Fameuil', 'age': 30}}, {'metadata': {'group': 3}, 'id':
            'Blacheville', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Blacheville',
            'age': 27}}, {'metadata': {'group': 3}, 'id': 'Favourite', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Favourite', 'age': 20}}, {'metadata': {'group': 3},
            'id': 'Dahlia', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Dahlia',
            'age': 19}}, {'metadata': {'group': 3}, 'id': 'Zephine', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Zephine', 'age': 17}}, {'metadata': {'group': 3}, 'id':
            'Fantine', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Fantine', 'age':
            16}}, {'metadata': {'group': 4}, 'id': 'Mme.Thenardier', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Mme.Thenardier', 'age': 37}}, {'metadata': {'group':
            4}, 'id': 'Thenardier', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Thenardier', 'age': 19}}, {'metadata': {'group': 5}, 'id': 'Cosette', 'label': 'Person',
            'type': 'logical', 'properties': {'name': 'Cosette', 'age': 24}}, {'metadata': {'group':
            4}, 'id': 'Javert', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Javert',
            'age': 31}}, {'metadata': {'group': 0}, 'id': 'Fauchelevent', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Fauchelevent', 'age': 38}}, {'metadata': {'group': 2},
            'id': 'Bamatabois', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Bamatabois', 'age': 21}}, {'metadata': {'group': 3}, 'id': 'Perpetue', 'label': 'Person',
            'type': 'logical', 'properties': {'name': 'Perpetue', 'age': 29}}, {'metadata': {'group':
            2}, 'id': 'Simplice', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Simplice', 'age': 19}}, {'metadata': {'group': 2}, 'id': 'Scaufflaire', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Scaufflaire', 'age': 19}},
            {'metadata': {'group': 2}, 'id': 'Woman1', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Woman1', 'age': 20}}, {'metadata': {'group': 2}, 'id': 'Judge',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Judge', 'age': 39}},
            {'metadata': {'group': 2}, 'id': 'Champmathieu', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Champmathieu', 'age': 45}}, {'metadata': {'group': 2}, 'id':
            'Brevet', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Brevet', 'age':
            35}}, {'metadata': {'group': 2}, 'id': 'Chenildieu', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Chenildieu', 'age': 30}}, {'metadata': {'group': 2}, 'id':
            'Cochepaille', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Cochepaille',
            'age': 32}}, {'metadata': {'group': 4}, 'id': 'Pontmercy', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Pontmercy', 'age': 22}}, {'metadata': {'group': 6},
            'id': 'Boulatruelle', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Boulatruelle', 'age': 21}}, {'metadata': {'group': 4}, 'id': 'Eponine', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Eponine', 'age': 20}}, {'metadata':
            {'group': 4}, 'id': 'Anzelma', 'label': 'Person', 'type': 'logical', 'properties':
            {'name': 'Anzelma', 'age': 190}}, {'metadata': {'group': 5}, 'id': 'Woman2', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Woman2', 'age': 18}}, {'metadata':
            {'group': 0}, 'id': 'MotherInnocent', 'label': 'Person', 'type': 'logical', 'properties':
            {'name': 'MotherInnocent', 'age': 28}}, {'metadata': {'group': 0}, 'id': 'Gribier',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Gribier', 'age': 41}},
            {'metadata': {'group': 7}, 'id': 'Jondrette', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Jondrette', 'age': 45}}, {'metadata': {'group': 7}, 'id':
            'Mme.Burgon', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Mme.Burgon',
            'age': 43}}, {'metadata': {'group': 8}, 'id': 'Gavroche', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Gavroche', 'age': 23}}, {'metadata': {'group': 5},
            'id': 'Gillenormand', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Gillenormand', 'age': 23}}, {'metadata': {'group': 5}, 'id': 'Magnon', 'label': 'Person',
            'type': 'logical', 'properties': {'name': 'Magnon', 'age': 36}}, {'metadata': {'group':
            5}, 'id': 'Mlle.Gillenormand', 'label': 'Person', 'type': 'logical', 'properties':
            {'name': 'Mlle.Gillenormand', 'age': 37}}, {'metadata': {'group': 5}, 'id':
            'Mme.Pontmercy', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Mme.Pontmercy', 'age': 38}}, {'metadata': {'group': 5}, 'id': 'Mlle.Vaubois', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Mlle.Vaubois', 'age': 28}},
            {'metadata': {'group': 5}, 'id': 'Lt.Gillenormand', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Lt.Gillenormand', 'age': 24}}, {'metadata': {'group': 8}, 'id':
            'Marius', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Marius', 'age':
            22}}, {'metadata': {'group': 5}, 'id': 'BaronessT', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'BaronessT', 'age': 12}}, {'metadata': {'group': 8}, 'id':
            'Mabeuf', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Mabeuf', 'age':
            11}}, {'metadata': {'group': 8}, 'id': 'Enjolras', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Enjolras', 'age': 10}}, {'metadata': {'group': 8}, 'id':
            'Combeferre', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Combeferre',
            'age': 9}}, {'metadata': {'group': 8}, 'id': 'Prouvaire', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Prouvaire', 'age': 8}}, {'metadata': {'group': 8},
            'id': 'Feuilly', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Feuilly',
            'age': 7}}, {'metadata': {'group': 8}, 'id': 'Courfeyrac', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Courfeyrac', 'age': 6}}, {'metadata': {'group': 8},
            'id': 'Bahorel', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Bahorel',
            'age': 18}}, {'metadata': {'group': 8}, 'id': 'Bossuet', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Bossuet', 'age': 17}}, {'metadata': {'group': 8}, 'id':
            'Joly', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Joly', 'age': 16}},
            {'metadata': {'group': 8}, 'id': 'Grantaire', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Grantaire', 'age': 15}}, {'metadata': {'group': 9}, 'id':
            'MotherPlutarch', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'MotherPlutarch', 'age': 25}}, {'metadata': {'group': 4}, 'id': 'Gueulemer', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Gueulemer', 'age': 27}}, {'metadata':
            {'group': 4}, 'id': 'Babet', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Babet', 'age': 29}}, {'metadata': {'group': 4}, 'id': 'Claquesous', 'label': 'Person',
            'type': 'logical', 'properties': {'name': 'Claquesous', 'age': 30}}, {'metadata':
            {'group': 4}, 'id': 'Montparnasse', 'label': 'Person', 'type': 'logical', 'properties':
            {'name': 'Montparnasse', 'age': 60}}, {'metadata': {'group': 5}, 'id': 'Toussaint',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Toussaint', 'age': 68}},
            {'metadata': {'group': 10}, 'id': 'Child1', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Child1', 'age': 8}}, {'metadata': {'group': 10}, 'id': 'Child2',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Child2', 'age': 8}},
            {'metadata': {'group': 4}, 'id': 'Brujon', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Brujon', 'age': 28}}, {'metadata': {'group': 8}, 'id':
            'Mme.Hucheloup', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Mme.Hucheloup', 'age': 78}}], 'edges': [{'type': 'logicalRel', 'label': 'Know', 'source':
            'Napoleon', 'target': 'Myriel', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Mlle.Baptistine', 'target': 'Myriel', 'metadata': {'value': 8}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Mme.Magloire', 'target': 'Myriel',
            'metadata': {'value': 10}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mme.Magloire', 'target': 'Mlle.Baptistine', 'metadata': {'value': 6}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'CountessdeLo', 'target': 'Myriel', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Geborand', 'target':
            'Myriel', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Champtercier', 'target': 'Myriel', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Cravatte', 'target': 'Myriel', 'metadata': {'value': 1}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Count', 'target': 'Myriel', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'OldMan', 'target':
            'Myriel', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Valjean', 'target': 'Labarre', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Valjean', 'target': 'Mme.Magloire', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Valjean', 'target': 'Mlle.Baptistine',
            'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Valjean',
            'target': 'Myriel', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Marguerite', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Mme.deR', 'target': 'Valjean', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Isabeau', 'target':
            'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Gervais', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Listolier', 'target': 'Tholomyes', 'metadata': {'value': 4}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Fameuil', 'target': 'Tholomyes', 'metadata':
            {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Fameuil', 'target':
            'Listolier', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Blacheville', 'target': 'Tholomyes', 'metadata': {'value': 4}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Blacheville', 'target': 'Listolier', 'metadata': {'value':
            4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Blacheville', 'target': 'Fameuil',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Favourite',
            'target': 'Tholomyes', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Favourite', 'target': 'Listolier', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Favourite', 'target': 'Fameuil', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Favourite', 'target':
            'Blacheville', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Dahlia', 'target': 'Tholomyes', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Dahlia', 'target': 'Listolier', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Dahlia', 'target':
            'Fameuil', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Dahlia', 'target': 'Blacheville', 'metadata': {'value': 3}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Dahlia', 'target': 'Favourite', 'metadata': {'value': 5}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Zephine', 'target': 'Tholomyes',
            'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Zephine',
            'target': 'Listolier', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Zephine', 'target': 'Fameuil', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Zephine', 'target': 'Blacheville', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Zephine', 'target':
            'Favourite', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Zephine', 'target': 'Dahlia', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Fantine', 'target': 'Tholomyes', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Fantine', 'target': 'Listolier', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Fantine', 'target':
            'Fameuil', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Fantine', 'target': 'Blacheville', 'metadata': {'value': 3}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Fantine', 'target': 'Favourite', 'metadata': {'value': 4}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Fantine', 'target': 'Dahlia',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Fantine',
            'target': 'Zephine', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Fantine', 'target': 'Marguerite', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Fantine', 'target': 'Valjean', 'metadata':
            {'value': 9}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Mme.Thenardier',
            'target': 'Fantine', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Mme.Thenardier', 'target': 'Valjean', 'metadata': {'value': 7}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Thenardier', 'target': 'Mme.Thenardier',
            'metadata': {'value': 13}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Thenardier', 'target': 'Fantine', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Thenardier', 'target': 'Valjean', 'metadata': {'value': 12}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Cosette', 'target': 'Mme.Thenardier',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Cosette',
            'target': 'Valjean', 'metadata': {'value': 31}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Cosette', 'target': 'Tholomyes', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Cosette', 'target': 'Thenardier', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Javert', 'target':
            'Valjean', 'metadata': {'value': 17}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Javert', 'target': 'Fantine', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Javert', 'target': 'Thenardier', 'metadata': {'value': 5}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Javert', 'target': 'Mme.Thenardier', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Javert', 'target':
            'Cosette', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Fauchelevent', 'target': 'Valjean', 'metadata': {'value': 8}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Fauchelevent', 'target': 'Javert', 'metadata': {'value': 1}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Bamatabois', 'target': 'Fantine',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bamatabois',
            'target': 'Javert', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Bamatabois', 'target': 'Valjean', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Perpetue', 'target': 'Fantine', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Simplice', 'target':
            'Perpetue', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Simplice', 'target': 'Valjean', 'metadata': {'value': 3}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Simplice', 'target': 'Fantine', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Simplice', 'target': 'Javert',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Scaufflaire', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Woman1', 'target': 'Valjean', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Woman1', 'target': 'Javert',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Judge',
            'target': 'Valjean', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Judge', 'target': 'Bamatabois', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Champmathieu', 'target': 'Valjean', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Champmathieu', 'target':
            'Judge', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Champmathieu', 'target': 'Bamatabois', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Brevet', 'target': 'Judge', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Brevet', 'target': 'Champmathieu',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Brevet',
            'target': 'Valjean', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Brevet', 'target': 'Bamatabois', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Chenildieu', 'target': 'Judge', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Chenildieu', 'target':
            'Champmathieu', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Chenildieu', 'target': 'Brevet', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Chenildieu', 'target': 'Valjean', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Chenildieu', 'target':
            'Bamatabois', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Cochepaille', 'target': 'Judge', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Cochepaille', 'target': 'Champmathieu', 'metadata': {'value':
            2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Cochepaille', 'target': 'Brevet',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Cochepaille', 'target': 'Chenildieu', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Cochepaille', 'target': 'Valjean', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Cochepaille', 'target': 'Bamatabois',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Pontmercy',
            'target': 'Thenardier', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Boulatruelle', 'target': 'Thenardier', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Eponine', 'target': 'Mme.Thenardier',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Eponine',
            'target': 'Thenardier', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Anzelma', 'target': 'Eponine', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Anzelma', 'target': 'Thenardier', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Anzelma', 'target':
            'Mme.Thenardier', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Woman2', 'target': 'Valjean', 'metadata': {'value': 3}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Woman2', 'target': 'Cosette', 'metadata': {'value': 1}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Woman2', 'target': 'Javert',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'MotherInnocent', 'target': 'Fauchelevent', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'MotherInnocent', 'target': 'Valjean',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gribier',
            'target': 'Fauchelevent', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Mme.Burgon', 'target': 'Jondrette', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Gavroche', 'target': 'Mme.Burgon', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gavroche', 'target':
            'Thenardier', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Gavroche', 'target': 'Javert', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Gavroche', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Gillenormand', 'target': 'Cosette', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gillenormand', 'target':
            'Valjean', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Magnon', 'target': 'Gillenormand', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Magnon', 'target': 'Mme.Thenardier', 'metadata': {'value':
            1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Mlle.Gillenormand', 'target':
            'Gillenormand', 'metadata': {'value': 9}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Mlle.Gillenormand', 'target': 'Cosette', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Mlle.Gillenormand', 'target': 'Valjean',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mme.Pontmercy', 'target': 'Mlle.Gillenormand', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Mme.Pontmercy', 'target': 'Pontmercy',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mlle.Vaubois', 'target': 'Mlle.Gillenormand', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Lt.Gillenormand', 'target': 'Mlle.Gillenormand',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Lt.Gillenormand', 'target': 'Gillenormand', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Lt.Gillenormand', 'target': 'Cosette',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Marius',
            'target': 'Mlle.Gillenormand', 'metadata': {'value': 6}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Marius', 'target': 'Gillenormand', 'metadata': {'value': 12}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Marius', 'target': 'Pontmercy', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Marius', 'target':
            'Lt.Gillenormand', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Marius', 'target': 'Cosette', 'metadata': {'value': 21}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Marius', 'target': 'Valjean', 'metadata':
            {'value': 19}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Marius', 'target':
            'Tholomyes', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Marius', 'target': 'Thenardier', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Marius', 'target': 'Eponine', 'metadata': {'value': 5}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Marius', 'target': 'Gavroche',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'BaronessT',
            'target': 'Gillenormand', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'BaronessT', 'target': 'Marius', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Mabeuf', 'target': 'Marius', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Mabeuf', 'target':
            'Eponine', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mabeuf', 'target': 'Gavroche', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Enjolras', 'target': 'Marius', 'metadata': {'value': 7}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Enjolras', 'target': 'Gavroche', 'metadata':
            {'value': 7}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Enjolras', 'target':
            'Javert', 'metadata': {'value': 6}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Enjolras', 'target': 'Mabeuf', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Enjolras', 'target': 'Valjean', 'metadata': {'value': 4}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Combeferre', 'target': 'Enjolras', 'metadata':
            {'value': 15}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Combeferre', 'target':
            'Marius', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Combeferre', 'target': 'Gavroche', 'metadata': {'value': 6}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Combeferre', 'target': 'Mabeuf', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Prouvaire', 'target': 'Gavroche',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Prouvaire',
            'target': 'Enjolras', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Prouvaire', 'target': 'Combeferre', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Feuilly', 'target': 'Gavroche', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Feuilly', 'target':
            'Enjolras', 'metadata': {'value': 6}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Feuilly', 'target': 'Prouvaire', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Feuilly', 'target': 'Combeferre', 'metadata': {'value': 5}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Feuilly', 'target': 'Mabeuf',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Feuilly',
            'target': 'Marius', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Courfeyrac', 'target': 'Marius', 'metadata': {'value': 9}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Courfeyrac', 'target': 'Enjolras', 'metadata':
            {'value': 17}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Courfeyrac', 'target':
            'Combeferre', 'metadata': {'value': 13}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Courfeyrac', 'target': 'Gavroche', 'metadata': {'value': 7}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Courfeyrac', 'target': 'Mabeuf', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Courfeyrac', 'target':
            'Eponine', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Courfeyrac', 'target': 'Feuilly', 'metadata': {'value': 6}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Courfeyrac', 'target': 'Prouvaire', 'metadata': {'value': 3}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Bahorel', 'target': 'Combeferre',
            'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bahorel',
            'target': 'Gavroche', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Bahorel', 'target': 'Courfeyrac', 'metadata': {'value': 6}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Bahorel', 'target': 'Mabeuf', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bahorel', 'target':
            'Enjolras', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Bahorel', 'target': 'Feuilly', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Bahorel', 'target': 'Prouvaire', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Bahorel', 'target': 'Marius', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bossuet', 'target':
            'Marius', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Bossuet', 'target': 'Courfeyrac', 'metadata': {'value': 12}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Bossuet', 'target': 'Gavroche', 'metadata': {'value': 5}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Bossuet', 'target': 'Bahorel',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bossuet',
            'target': 'Enjolras', 'metadata': {'value': 10}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Bossuet', 'target': 'Feuilly', 'metadata': {'value': 6}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Bossuet', 'target': 'Prouvaire', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bossuet', 'target':
            'Combeferre', 'metadata': {'value': 9}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Bossuet', 'target': 'Mabeuf', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Bossuet', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Joly', 'target': 'Bahorel', 'metadata':
            {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Joly', 'target':
            'Bossuet', 'metadata': {'value': 7}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Joly', 'target': 'Gavroche', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Joly', 'target': 'Courfeyrac', 'metadata': {'value': 5}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Joly', 'target': 'Enjolras', 'metadata':
            {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Joly', 'target':
            'Feuilly', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Joly', 'target': 'Prouvaire', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Joly', 'target': 'Combeferre', 'metadata': {'value': 5}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Joly', 'target': 'Mabeuf', 'metadata': {'value':
            1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Joly', 'target': 'Marius',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Grantaire',
            'target': 'Bossuet', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Grantaire', 'target': 'Enjolras', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Grantaire', 'target': 'Combeferre', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Grantaire', 'target':
            'Courfeyrac', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Grantaire', 'target': 'Joly', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Grantaire', 'target': 'Gavroche', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Grantaire', 'target': 'Bahorel', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Grantaire', 'target':
            'Feuilly', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Grantaire', 'target': 'Prouvaire', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'MotherPlutarch', 'target': 'Mabeuf', 'metadata': {'value':
            3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gueulemer', 'target':
            'Thenardier', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Gueulemer', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Gueulemer', 'target': 'Mme.Thenardier', 'metadata': {'value':
            1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gueulemer', 'target': 'Javert',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gueulemer',
            'target': 'Gavroche', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Gueulemer', 'target': 'Eponine', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Babet', 'target': 'Thenardier', 'metadata':
            {'value': 6}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Babet', 'target':
            'Gueulemer', 'metadata': {'value': 6}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Babet', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Babet', 'target': 'Mme.Thenardier', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Babet', 'target': 'Javert', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Babet', 'target':
            'Gavroche', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Babet', 'target': 'Eponine', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Claquesous', 'target': 'Thenardier', 'metadata': {'value': 4}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Claquesous', 'target': 'Babet',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Claquesous',
            'target': 'Gueulemer', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Claquesous', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Claquesous', 'target': 'Mme.Thenardier',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Claquesous',
            'target': 'Javert', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Claquesous', 'target': 'Eponine', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Claquesous', 'target': 'Enjolras', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Montparnasse', 'target':
            'Javert', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Montparnasse', 'target': 'Babet', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Montparnasse', 'target': 'Gueulemer', 'metadata': {'value':
            2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Montparnasse', 'target':
            'Claquesous', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Montparnasse', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Montparnasse', 'target': 'Gavroche', 'metadata': {'value':
            1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Montparnasse', 'target':
            'Eponine', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Montparnasse', 'target': 'Thenardier', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Toussaint', 'target': 'Cosette', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Toussaint', 'target': 'Javert',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Toussaint',
            'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Child1', 'target': 'Gavroche', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Child2', 'target': 'Gavroche', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Child2', 'target':
            'Child1', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Brujon', 'target': 'Babet', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Brujon', 'target': 'Gueulemer', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Brujon', 'target': 'Thenardier', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Brujon', 'target':
            'Gavroche', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Brujon', 'target': 'Eponine', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Brujon', 'target': 'Claquesous', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Brujon', 'target': 'Montparnasse', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Mme.Hucheloup',
            'target': 'Bossuet', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Mme.Hucheloup', 'target': 'Joly', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Mme.Hucheloup', 'target': 'Grantaire',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mme.Hucheloup', 'target': 'Bahorel', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Mme.Hucheloup', 'target': 'Courfeyrac', 'metadata': {'value':
            1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Mme.Hucheloup', 'target':
            'Gavroche', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mme.Hucheloup', 'target': 'Enjolras', 'metadata': {'value': 1}}]}.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Any | Error | PostLoadOntologyIdGraphLoadResponse401Type1 | Error | PostLoadOntologyIdGraphLoadResponse403Type1 | Error | PostLoadOntologyIdGraphLoadResponse404Type1 | Error | PostLoadOntologyIdGraphLoadResponse500Type1
     """


    return sync_detailed(
        id=id,
client=client,
body=body,
directive=directive,

    ).parsed

async def asyncio_detailed(
    id: str,
    *,
    client: AuthenticatedClient | Client,
    body: LogicalGraph,
    directive: str,

) -> Response[Any | Error | PostLoadOntologyIdGraphLoadResponse401Type1 | Error | PostLoadOntologyIdGraphLoadResponse403Type1 | Error | PostLoadOntologyIdGraphLoadResponse404Type1 | Error | PostLoadOntologyIdGraphLoadResponse500Type1]:
    """ Load Logical graph into DB according to specific ontology Transformer (see /catalog/ontology)

     Load Logical graph into DB according to specific ontology Transformer

    Args:
        id (str):
        directive (str):
        body (LogicalGraph):  Example: {'nodes': [{'metadata': {'group': 1}, 'id': 'Myriel',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Myriel', 'age': 43}},
            {'metadata': {'group': 1}, 'id': 'Napoleon', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Napoleon', 'age': 68}}, {'metadata': {'group': 1}, 'id':
            'Mlle.Baptistine', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Mlle.Baptistine', 'age': 21}}, {'metadata': {'group': 1}, 'id': 'Mme.Magloire', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Mme.Magloire', 'age': 13}},
            {'metadata': {'group': 1}, 'id': 'CountessdeLo', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'CountessdeLo', 'age': 32}}, {'metadata': {'group': 1}, 'id':
            'Geborand', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Geborand',
            'age': 73}}, {'metadata': {'group': 1}, 'id': 'Champtercier', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Champtercier', 'age': 51}}, {'metadata': {'group': 1},
            'id': 'Cravatte', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Cravatte',
            'age': 23}}, {'metadata': {'group': 1}, 'id': 'Count', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Count', 'age': 58}}, {'metadata': {'group': 1}, 'id':
            'OldMan', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'OldMan', 'age':
            70}}, {'metadata': {'group': 2}, 'id': 'Labarre', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Labarre', 'age': 27}}, {'metadata': {'group': 2}, 'id': 'Valjean',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Valjean', 'age': 25}},
            {'metadata': {'group': 3}, 'id': 'Marguerite', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Marguerite', 'age': 40}}, {'metadata': {'group': 2}, 'id':
            'Mme.deR', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Mme.deR', 'age':
            9}}, {'metadata': {'group': 2}, 'id': 'Isabeau', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Isabeau', 'age': 10}}, {'metadata': {'group': 2}, 'id': 'Gervais',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Gervais', 'age': 36}},
            {'metadata': {'group': 3}, 'id': 'Tholomyes', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Tholomyes', 'age': 42}}, {'metadata': {'group': 3}, 'id':
            'Listolier', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Listolier',
            'age': 31}}, {'metadata': {'group': 3}, 'id': 'Fameuil', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Fameuil', 'age': 30}}, {'metadata': {'group': 3}, 'id':
            'Blacheville', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Blacheville',
            'age': 27}}, {'metadata': {'group': 3}, 'id': 'Favourite', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Favourite', 'age': 20}}, {'metadata': {'group': 3},
            'id': 'Dahlia', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Dahlia',
            'age': 19}}, {'metadata': {'group': 3}, 'id': 'Zephine', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Zephine', 'age': 17}}, {'metadata': {'group': 3}, 'id':
            'Fantine', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Fantine', 'age':
            16}}, {'metadata': {'group': 4}, 'id': 'Mme.Thenardier', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Mme.Thenardier', 'age': 37}}, {'metadata': {'group':
            4}, 'id': 'Thenardier', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Thenardier', 'age': 19}}, {'metadata': {'group': 5}, 'id': 'Cosette', 'label': 'Person',
            'type': 'logical', 'properties': {'name': 'Cosette', 'age': 24}}, {'metadata': {'group':
            4}, 'id': 'Javert', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Javert',
            'age': 31}}, {'metadata': {'group': 0}, 'id': 'Fauchelevent', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Fauchelevent', 'age': 38}}, {'metadata': {'group': 2},
            'id': 'Bamatabois', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Bamatabois', 'age': 21}}, {'metadata': {'group': 3}, 'id': 'Perpetue', 'label': 'Person',
            'type': 'logical', 'properties': {'name': 'Perpetue', 'age': 29}}, {'metadata': {'group':
            2}, 'id': 'Simplice', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Simplice', 'age': 19}}, {'metadata': {'group': 2}, 'id': 'Scaufflaire', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Scaufflaire', 'age': 19}},
            {'metadata': {'group': 2}, 'id': 'Woman1', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Woman1', 'age': 20}}, {'metadata': {'group': 2}, 'id': 'Judge',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Judge', 'age': 39}},
            {'metadata': {'group': 2}, 'id': 'Champmathieu', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Champmathieu', 'age': 45}}, {'metadata': {'group': 2}, 'id':
            'Brevet', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Brevet', 'age':
            35}}, {'metadata': {'group': 2}, 'id': 'Chenildieu', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Chenildieu', 'age': 30}}, {'metadata': {'group': 2}, 'id':
            'Cochepaille', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Cochepaille',
            'age': 32}}, {'metadata': {'group': 4}, 'id': 'Pontmercy', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Pontmercy', 'age': 22}}, {'metadata': {'group': 6},
            'id': 'Boulatruelle', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Boulatruelle', 'age': 21}}, {'metadata': {'group': 4}, 'id': 'Eponine', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Eponine', 'age': 20}}, {'metadata':
            {'group': 4}, 'id': 'Anzelma', 'label': 'Person', 'type': 'logical', 'properties':
            {'name': 'Anzelma', 'age': 190}}, {'metadata': {'group': 5}, 'id': 'Woman2', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Woman2', 'age': 18}}, {'metadata':
            {'group': 0}, 'id': 'MotherInnocent', 'label': 'Person', 'type': 'logical', 'properties':
            {'name': 'MotherInnocent', 'age': 28}}, {'metadata': {'group': 0}, 'id': 'Gribier',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Gribier', 'age': 41}},
            {'metadata': {'group': 7}, 'id': 'Jondrette', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Jondrette', 'age': 45}}, {'metadata': {'group': 7}, 'id':
            'Mme.Burgon', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Mme.Burgon',
            'age': 43}}, {'metadata': {'group': 8}, 'id': 'Gavroche', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Gavroche', 'age': 23}}, {'metadata': {'group': 5},
            'id': 'Gillenormand', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Gillenormand', 'age': 23}}, {'metadata': {'group': 5}, 'id': 'Magnon', 'label': 'Person',
            'type': 'logical', 'properties': {'name': 'Magnon', 'age': 36}}, {'metadata': {'group':
            5}, 'id': 'Mlle.Gillenormand', 'label': 'Person', 'type': 'logical', 'properties':
            {'name': 'Mlle.Gillenormand', 'age': 37}}, {'metadata': {'group': 5}, 'id':
            'Mme.Pontmercy', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Mme.Pontmercy', 'age': 38}}, {'metadata': {'group': 5}, 'id': 'Mlle.Vaubois', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Mlle.Vaubois', 'age': 28}},
            {'metadata': {'group': 5}, 'id': 'Lt.Gillenormand', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Lt.Gillenormand', 'age': 24}}, {'metadata': {'group': 8}, 'id':
            'Marius', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Marius', 'age':
            22}}, {'metadata': {'group': 5}, 'id': 'BaronessT', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'BaronessT', 'age': 12}}, {'metadata': {'group': 8}, 'id':
            'Mabeuf', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Mabeuf', 'age':
            11}}, {'metadata': {'group': 8}, 'id': 'Enjolras', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Enjolras', 'age': 10}}, {'metadata': {'group': 8}, 'id':
            'Combeferre', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Combeferre',
            'age': 9}}, {'metadata': {'group': 8}, 'id': 'Prouvaire', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Prouvaire', 'age': 8}}, {'metadata': {'group': 8},
            'id': 'Feuilly', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Feuilly',
            'age': 7}}, {'metadata': {'group': 8}, 'id': 'Courfeyrac', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Courfeyrac', 'age': 6}}, {'metadata': {'group': 8},
            'id': 'Bahorel', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Bahorel',
            'age': 18}}, {'metadata': {'group': 8}, 'id': 'Bossuet', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Bossuet', 'age': 17}}, {'metadata': {'group': 8}, 'id':
            'Joly', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Joly', 'age': 16}},
            {'metadata': {'group': 8}, 'id': 'Grantaire', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Grantaire', 'age': 15}}, {'metadata': {'group': 9}, 'id':
            'MotherPlutarch', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'MotherPlutarch', 'age': 25}}, {'metadata': {'group': 4}, 'id': 'Gueulemer', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Gueulemer', 'age': 27}}, {'metadata':
            {'group': 4}, 'id': 'Babet', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Babet', 'age': 29}}, {'metadata': {'group': 4}, 'id': 'Claquesous', 'label': 'Person',
            'type': 'logical', 'properties': {'name': 'Claquesous', 'age': 30}}, {'metadata':
            {'group': 4}, 'id': 'Montparnasse', 'label': 'Person', 'type': 'logical', 'properties':
            {'name': 'Montparnasse', 'age': 60}}, {'metadata': {'group': 5}, 'id': 'Toussaint',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Toussaint', 'age': 68}},
            {'metadata': {'group': 10}, 'id': 'Child1', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Child1', 'age': 8}}, {'metadata': {'group': 10}, 'id': 'Child2',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Child2', 'age': 8}},
            {'metadata': {'group': 4}, 'id': 'Brujon', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Brujon', 'age': 28}}, {'metadata': {'group': 8}, 'id':
            'Mme.Hucheloup', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Mme.Hucheloup', 'age': 78}}], 'edges': [{'type': 'logicalRel', 'label': 'Know', 'source':
            'Napoleon', 'target': 'Myriel', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Mlle.Baptistine', 'target': 'Myriel', 'metadata': {'value': 8}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Mme.Magloire', 'target': 'Myriel',
            'metadata': {'value': 10}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mme.Magloire', 'target': 'Mlle.Baptistine', 'metadata': {'value': 6}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'CountessdeLo', 'target': 'Myriel', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Geborand', 'target':
            'Myriel', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Champtercier', 'target': 'Myriel', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Cravatte', 'target': 'Myriel', 'metadata': {'value': 1}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Count', 'target': 'Myriel', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'OldMan', 'target':
            'Myriel', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Valjean', 'target': 'Labarre', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Valjean', 'target': 'Mme.Magloire', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Valjean', 'target': 'Mlle.Baptistine',
            'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Valjean',
            'target': 'Myriel', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Marguerite', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Mme.deR', 'target': 'Valjean', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Isabeau', 'target':
            'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Gervais', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Listolier', 'target': 'Tholomyes', 'metadata': {'value': 4}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Fameuil', 'target': 'Tholomyes', 'metadata':
            {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Fameuil', 'target':
            'Listolier', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Blacheville', 'target': 'Tholomyes', 'metadata': {'value': 4}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Blacheville', 'target': 'Listolier', 'metadata': {'value':
            4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Blacheville', 'target': 'Fameuil',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Favourite',
            'target': 'Tholomyes', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Favourite', 'target': 'Listolier', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Favourite', 'target': 'Fameuil', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Favourite', 'target':
            'Blacheville', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Dahlia', 'target': 'Tholomyes', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Dahlia', 'target': 'Listolier', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Dahlia', 'target':
            'Fameuil', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Dahlia', 'target': 'Blacheville', 'metadata': {'value': 3}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Dahlia', 'target': 'Favourite', 'metadata': {'value': 5}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Zephine', 'target': 'Tholomyes',
            'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Zephine',
            'target': 'Listolier', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Zephine', 'target': 'Fameuil', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Zephine', 'target': 'Blacheville', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Zephine', 'target':
            'Favourite', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Zephine', 'target': 'Dahlia', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Fantine', 'target': 'Tholomyes', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Fantine', 'target': 'Listolier', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Fantine', 'target':
            'Fameuil', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Fantine', 'target': 'Blacheville', 'metadata': {'value': 3}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Fantine', 'target': 'Favourite', 'metadata': {'value': 4}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Fantine', 'target': 'Dahlia',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Fantine',
            'target': 'Zephine', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Fantine', 'target': 'Marguerite', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Fantine', 'target': 'Valjean', 'metadata':
            {'value': 9}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Mme.Thenardier',
            'target': 'Fantine', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Mme.Thenardier', 'target': 'Valjean', 'metadata': {'value': 7}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Thenardier', 'target': 'Mme.Thenardier',
            'metadata': {'value': 13}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Thenardier', 'target': 'Fantine', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Thenardier', 'target': 'Valjean', 'metadata': {'value': 12}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Cosette', 'target': 'Mme.Thenardier',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Cosette',
            'target': 'Valjean', 'metadata': {'value': 31}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Cosette', 'target': 'Tholomyes', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Cosette', 'target': 'Thenardier', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Javert', 'target':
            'Valjean', 'metadata': {'value': 17}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Javert', 'target': 'Fantine', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Javert', 'target': 'Thenardier', 'metadata': {'value': 5}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Javert', 'target': 'Mme.Thenardier', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Javert', 'target':
            'Cosette', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Fauchelevent', 'target': 'Valjean', 'metadata': {'value': 8}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Fauchelevent', 'target': 'Javert', 'metadata': {'value': 1}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Bamatabois', 'target': 'Fantine',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bamatabois',
            'target': 'Javert', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Bamatabois', 'target': 'Valjean', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Perpetue', 'target': 'Fantine', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Simplice', 'target':
            'Perpetue', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Simplice', 'target': 'Valjean', 'metadata': {'value': 3}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Simplice', 'target': 'Fantine', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Simplice', 'target': 'Javert',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Scaufflaire', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Woman1', 'target': 'Valjean', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Woman1', 'target': 'Javert',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Judge',
            'target': 'Valjean', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Judge', 'target': 'Bamatabois', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Champmathieu', 'target': 'Valjean', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Champmathieu', 'target':
            'Judge', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Champmathieu', 'target': 'Bamatabois', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Brevet', 'target': 'Judge', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Brevet', 'target': 'Champmathieu',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Brevet',
            'target': 'Valjean', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Brevet', 'target': 'Bamatabois', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Chenildieu', 'target': 'Judge', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Chenildieu', 'target':
            'Champmathieu', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Chenildieu', 'target': 'Brevet', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Chenildieu', 'target': 'Valjean', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Chenildieu', 'target':
            'Bamatabois', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Cochepaille', 'target': 'Judge', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Cochepaille', 'target': 'Champmathieu', 'metadata': {'value':
            2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Cochepaille', 'target': 'Brevet',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Cochepaille', 'target': 'Chenildieu', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Cochepaille', 'target': 'Valjean', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Cochepaille', 'target': 'Bamatabois',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Pontmercy',
            'target': 'Thenardier', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Boulatruelle', 'target': 'Thenardier', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Eponine', 'target': 'Mme.Thenardier',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Eponine',
            'target': 'Thenardier', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Anzelma', 'target': 'Eponine', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Anzelma', 'target': 'Thenardier', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Anzelma', 'target':
            'Mme.Thenardier', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Woman2', 'target': 'Valjean', 'metadata': {'value': 3}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Woman2', 'target': 'Cosette', 'metadata': {'value': 1}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Woman2', 'target': 'Javert',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'MotherInnocent', 'target': 'Fauchelevent', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'MotherInnocent', 'target': 'Valjean',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gribier',
            'target': 'Fauchelevent', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Mme.Burgon', 'target': 'Jondrette', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Gavroche', 'target': 'Mme.Burgon', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gavroche', 'target':
            'Thenardier', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Gavroche', 'target': 'Javert', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Gavroche', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Gillenormand', 'target': 'Cosette', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gillenormand', 'target':
            'Valjean', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Magnon', 'target': 'Gillenormand', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Magnon', 'target': 'Mme.Thenardier', 'metadata': {'value':
            1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Mlle.Gillenormand', 'target':
            'Gillenormand', 'metadata': {'value': 9}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Mlle.Gillenormand', 'target': 'Cosette', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Mlle.Gillenormand', 'target': 'Valjean',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mme.Pontmercy', 'target': 'Mlle.Gillenormand', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Mme.Pontmercy', 'target': 'Pontmercy',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mlle.Vaubois', 'target': 'Mlle.Gillenormand', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Lt.Gillenormand', 'target': 'Mlle.Gillenormand',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Lt.Gillenormand', 'target': 'Gillenormand', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Lt.Gillenormand', 'target': 'Cosette',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Marius',
            'target': 'Mlle.Gillenormand', 'metadata': {'value': 6}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Marius', 'target': 'Gillenormand', 'metadata': {'value': 12}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Marius', 'target': 'Pontmercy', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Marius', 'target':
            'Lt.Gillenormand', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Marius', 'target': 'Cosette', 'metadata': {'value': 21}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Marius', 'target': 'Valjean', 'metadata':
            {'value': 19}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Marius', 'target':
            'Tholomyes', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Marius', 'target': 'Thenardier', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Marius', 'target': 'Eponine', 'metadata': {'value': 5}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Marius', 'target': 'Gavroche',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'BaronessT',
            'target': 'Gillenormand', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'BaronessT', 'target': 'Marius', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Mabeuf', 'target': 'Marius', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Mabeuf', 'target':
            'Eponine', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mabeuf', 'target': 'Gavroche', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Enjolras', 'target': 'Marius', 'metadata': {'value': 7}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Enjolras', 'target': 'Gavroche', 'metadata':
            {'value': 7}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Enjolras', 'target':
            'Javert', 'metadata': {'value': 6}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Enjolras', 'target': 'Mabeuf', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Enjolras', 'target': 'Valjean', 'metadata': {'value': 4}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Combeferre', 'target': 'Enjolras', 'metadata':
            {'value': 15}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Combeferre', 'target':
            'Marius', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Combeferre', 'target': 'Gavroche', 'metadata': {'value': 6}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Combeferre', 'target': 'Mabeuf', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Prouvaire', 'target': 'Gavroche',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Prouvaire',
            'target': 'Enjolras', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Prouvaire', 'target': 'Combeferre', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Feuilly', 'target': 'Gavroche', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Feuilly', 'target':
            'Enjolras', 'metadata': {'value': 6}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Feuilly', 'target': 'Prouvaire', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Feuilly', 'target': 'Combeferre', 'metadata': {'value': 5}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Feuilly', 'target': 'Mabeuf',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Feuilly',
            'target': 'Marius', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Courfeyrac', 'target': 'Marius', 'metadata': {'value': 9}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Courfeyrac', 'target': 'Enjolras', 'metadata':
            {'value': 17}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Courfeyrac', 'target':
            'Combeferre', 'metadata': {'value': 13}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Courfeyrac', 'target': 'Gavroche', 'metadata': {'value': 7}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Courfeyrac', 'target': 'Mabeuf', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Courfeyrac', 'target':
            'Eponine', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Courfeyrac', 'target': 'Feuilly', 'metadata': {'value': 6}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Courfeyrac', 'target': 'Prouvaire', 'metadata': {'value': 3}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Bahorel', 'target': 'Combeferre',
            'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bahorel',
            'target': 'Gavroche', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Bahorel', 'target': 'Courfeyrac', 'metadata': {'value': 6}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Bahorel', 'target': 'Mabeuf', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bahorel', 'target':
            'Enjolras', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Bahorel', 'target': 'Feuilly', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Bahorel', 'target': 'Prouvaire', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Bahorel', 'target': 'Marius', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bossuet', 'target':
            'Marius', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Bossuet', 'target': 'Courfeyrac', 'metadata': {'value': 12}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Bossuet', 'target': 'Gavroche', 'metadata': {'value': 5}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Bossuet', 'target': 'Bahorel',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bossuet',
            'target': 'Enjolras', 'metadata': {'value': 10}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Bossuet', 'target': 'Feuilly', 'metadata': {'value': 6}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Bossuet', 'target': 'Prouvaire', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bossuet', 'target':
            'Combeferre', 'metadata': {'value': 9}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Bossuet', 'target': 'Mabeuf', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Bossuet', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Joly', 'target': 'Bahorel', 'metadata':
            {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Joly', 'target':
            'Bossuet', 'metadata': {'value': 7}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Joly', 'target': 'Gavroche', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Joly', 'target': 'Courfeyrac', 'metadata': {'value': 5}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Joly', 'target': 'Enjolras', 'metadata':
            {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Joly', 'target':
            'Feuilly', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Joly', 'target': 'Prouvaire', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Joly', 'target': 'Combeferre', 'metadata': {'value': 5}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Joly', 'target': 'Mabeuf', 'metadata': {'value':
            1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Joly', 'target': 'Marius',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Grantaire',
            'target': 'Bossuet', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Grantaire', 'target': 'Enjolras', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Grantaire', 'target': 'Combeferre', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Grantaire', 'target':
            'Courfeyrac', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Grantaire', 'target': 'Joly', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Grantaire', 'target': 'Gavroche', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Grantaire', 'target': 'Bahorel', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Grantaire', 'target':
            'Feuilly', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Grantaire', 'target': 'Prouvaire', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'MotherPlutarch', 'target': 'Mabeuf', 'metadata': {'value':
            3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gueulemer', 'target':
            'Thenardier', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Gueulemer', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Gueulemer', 'target': 'Mme.Thenardier', 'metadata': {'value':
            1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gueulemer', 'target': 'Javert',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gueulemer',
            'target': 'Gavroche', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Gueulemer', 'target': 'Eponine', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Babet', 'target': 'Thenardier', 'metadata':
            {'value': 6}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Babet', 'target':
            'Gueulemer', 'metadata': {'value': 6}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Babet', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Babet', 'target': 'Mme.Thenardier', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Babet', 'target': 'Javert', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Babet', 'target':
            'Gavroche', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Babet', 'target': 'Eponine', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Claquesous', 'target': 'Thenardier', 'metadata': {'value': 4}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Claquesous', 'target': 'Babet',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Claquesous',
            'target': 'Gueulemer', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Claquesous', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Claquesous', 'target': 'Mme.Thenardier',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Claquesous',
            'target': 'Javert', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Claquesous', 'target': 'Eponine', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Claquesous', 'target': 'Enjolras', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Montparnasse', 'target':
            'Javert', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Montparnasse', 'target': 'Babet', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Montparnasse', 'target': 'Gueulemer', 'metadata': {'value':
            2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Montparnasse', 'target':
            'Claquesous', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Montparnasse', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Montparnasse', 'target': 'Gavroche', 'metadata': {'value':
            1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Montparnasse', 'target':
            'Eponine', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Montparnasse', 'target': 'Thenardier', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Toussaint', 'target': 'Cosette', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Toussaint', 'target': 'Javert',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Toussaint',
            'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Child1', 'target': 'Gavroche', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Child2', 'target': 'Gavroche', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Child2', 'target':
            'Child1', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Brujon', 'target': 'Babet', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Brujon', 'target': 'Gueulemer', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Brujon', 'target': 'Thenardier', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Brujon', 'target':
            'Gavroche', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Brujon', 'target': 'Eponine', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Brujon', 'target': 'Claquesous', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Brujon', 'target': 'Montparnasse', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Mme.Hucheloup',
            'target': 'Bossuet', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Mme.Hucheloup', 'target': 'Joly', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Mme.Hucheloup', 'target': 'Grantaire',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mme.Hucheloup', 'target': 'Bahorel', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Mme.Hucheloup', 'target': 'Courfeyrac', 'metadata': {'value':
            1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Mme.Hucheloup', 'target':
            'Gavroche', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mme.Hucheloup', 'target': 'Enjolras', 'metadata': {'value': 1}}]}.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[Any | Error | PostLoadOntologyIdGraphLoadResponse401Type1 | Error | PostLoadOntologyIdGraphLoadResponse403Type1 | Error | PostLoadOntologyIdGraphLoadResponse404Type1 | Error | PostLoadOntologyIdGraphLoadResponse500Type1]
     """


    kwargs = _get_kwargs(
        id=id,
body=body,
directive=directive,

    )

    response = await client.get_async_httpx_client().request(
        **kwargs
    )

    return _build_response(client=client, response=response)

async def asyncio(
    id: str,
    *,
    client: AuthenticatedClient | Client,
    body: LogicalGraph,
    directive: str,

) -> Any | Error | PostLoadOntologyIdGraphLoadResponse401Type1 | Error | PostLoadOntologyIdGraphLoadResponse403Type1 | Error | PostLoadOntologyIdGraphLoadResponse404Type1 | Error | PostLoadOntologyIdGraphLoadResponse500Type1 | None:
    """ Load Logical graph into DB according to specific ontology Transformer (see /catalog/ontology)

     Load Logical graph into DB according to specific ontology Transformer

    Args:
        id (str):
        directive (str):
        body (LogicalGraph):  Example: {'nodes': [{'metadata': {'group': 1}, 'id': 'Myriel',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Myriel', 'age': 43}},
            {'metadata': {'group': 1}, 'id': 'Napoleon', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Napoleon', 'age': 68}}, {'metadata': {'group': 1}, 'id':
            'Mlle.Baptistine', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Mlle.Baptistine', 'age': 21}}, {'metadata': {'group': 1}, 'id': 'Mme.Magloire', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Mme.Magloire', 'age': 13}},
            {'metadata': {'group': 1}, 'id': 'CountessdeLo', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'CountessdeLo', 'age': 32}}, {'metadata': {'group': 1}, 'id':
            'Geborand', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Geborand',
            'age': 73}}, {'metadata': {'group': 1}, 'id': 'Champtercier', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Champtercier', 'age': 51}}, {'metadata': {'group': 1},
            'id': 'Cravatte', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Cravatte',
            'age': 23}}, {'metadata': {'group': 1}, 'id': 'Count', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Count', 'age': 58}}, {'metadata': {'group': 1}, 'id':
            'OldMan', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'OldMan', 'age':
            70}}, {'metadata': {'group': 2}, 'id': 'Labarre', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Labarre', 'age': 27}}, {'metadata': {'group': 2}, 'id': 'Valjean',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Valjean', 'age': 25}},
            {'metadata': {'group': 3}, 'id': 'Marguerite', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Marguerite', 'age': 40}}, {'metadata': {'group': 2}, 'id':
            'Mme.deR', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Mme.deR', 'age':
            9}}, {'metadata': {'group': 2}, 'id': 'Isabeau', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Isabeau', 'age': 10}}, {'metadata': {'group': 2}, 'id': 'Gervais',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Gervais', 'age': 36}},
            {'metadata': {'group': 3}, 'id': 'Tholomyes', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Tholomyes', 'age': 42}}, {'metadata': {'group': 3}, 'id':
            'Listolier', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Listolier',
            'age': 31}}, {'metadata': {'group': 3}, 'id': 'Fameuil', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Fameuil', 'age': 30}}, {'metadata': {'group': 3}, 'id':
            'Blacheville', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Blacheville',
            'age': 27}}, {'metadata': {'group': 3}, 'id': 'Favourite', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Favourite', 'age': 20}}, {'metadata': {'group': 3},
            'id': 'Dahlia', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Dahlia',
            'age': 19}}, {'metadata': {'group': 3}, 'id': 'Zephine', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Zephine', 'age': 17}}, {'metadata': {'group': 3}, 'id':
            'Fantine', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Fantine', 'age':
            16}}, {'metadata': {'group': 4}, 'id': 'Mme.Thenardier', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Mme.Thenardier', 'age': 37}}, {'metadata': {'group':
            4}, 'id': 'Thenardier', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Thenardier', 'age': 19}}, {'metadata': {'group': 5}, 'id': 'Cosette', 'label': 'Person',
            'type': 'logical', 'properties': {'name': 'Cosette', 'age': 24}}, {'metadata': {'group':
            4}, 'id': 'Javert', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Javert',
            'age': 31}}, {'metadata': {'group': 0}, 'id': 'Fauchelevent', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Fauchelevent', 'age': 38}}, {'metadata': {'group': 2},
            'id': 'Bamatabois', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Bamatabois', 'age': 21}}, {'metadata': {'group': 3}, 'id': 'Perpetue', 'label': 'Person',
            'type': 'logical', 'properties': {'name': 'Perpetue', 'age': 29}}, {'metadata': {'group':
            2}, 'id': 'Simplice', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Simplice', 'age': 19}}, {'metadata': {'group': 2}, 'id': 'Scaufflaire', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Scaufflaire', 'age': 19}},
            {'metadata': {'group': 2}, 'id': 'Woman1', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Woman1', 'age': 20}}, {'metadata': {'group': 2}, 'id': 'Judge',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Judge', 'age': 39}},
            {'metadata': {'group': 2}, 'id': 'Champmathieu', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Champmathieu', 'age': 45}}, {'metadata': {'group': 2}, 'id':
            'Brevet', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Brevet', 'age':
            35}}, {'metadata': {'group': 2}, 'id': 'Chenildieu', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Chenildieu', 'age': 30}}, {'metadata': {'group': 2}, 'id':
            'Cochepaille', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Cochepaille',
            'age': 32}}, {'metadata': {'group': 4}, 'id': 'Pontmercy', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Pontmercy', 'age': 22}}, {'metadata': {'group': 6},
            'id': 'Boulatruelle', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Boulatruelle', 'age': 21}}, {'metadata': {'group': 4}, 'id': 'Eponine', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Eponine', 'age': 20}}, {'metadata':
            {'group': 4}, 'id': 'Anzelma', 'label': 'Person', 'type': 'logical', 'properties':
            {'name': 'Anzelma', 'age': 190}}, {'metadata': {'group': 5}, 'id': 'Woman2', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Woman2', 'age': 18}}, {'metadata':
            {'group': 0}, 'id': 'MotherInnocent', 'label': 'Person', 'type': 'logical', 'properties':
            {'name': 'MotherInnocent', 'age': 28}}, {'metadata': {'group': 0}, 'id': 'Gribier',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Gribier', 'age': 41}},
            {'metadata': {'group': 7}, 'id': 'Jondrette', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Jondrette', 'age': 45}}, {'metadata': {'group': 7}, 'id':
            'Mme.Burgon', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Mme.Burgon',
            'age': 43}}, {'metadata': {'group': 8}, 'id': 'Gavroche', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Gavroche', 'age': 23}}, {'metadata': {'group': 5},
            'id': 'Gillenormand', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Gillenormand', 'age': 23}}, {'metadata': {'group': 5}, 'id': 'Magnon', 'label': 'Person',
            'type': 'logical', 'properties': {'name': 'Magnon', 'age': 36}}, {'metadata': {'group':
            5}, 'id': 'Mlle.Gillenormand', 'label': 'Person', 'type': 'logical', 'properties':
            {'name': 'Mlle.Gillenormand', 'age': 37}}, {'metadata': {'group': 5}, 'id':
            'Mme.Pontmercy', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Mme.Pontmercy', 'age': 38}}, {'metadata': {'group': 5}, 'id': 'Mlle.Vaubois', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Mlle.Vaubois', 'age': 28}},
            {'metadata': {'group': 5}, 'id': 'Lt.Gillenormand', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Lt.Gillenormand', 'age': 24}}, {'metadata': {'group': 8}, 'id':
            'Marius', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Marius', 'age':
            22}}, {'metadata': {'group': 5}, 'id': 'BaronessT', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'BaronessT', 'age': 12}}, {'metadata': {'group': 8}, 'id':
            'Mabeuf', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Mabeuf', 'age':
            11}}, {'metadata': {'group': 8}, 'id': 'Enjolras', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Enjolras', 'age': 10}}, {'metadata': {'group': 8}, 'id':
            'Combeferre', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Combeferre',
            'age': 9}}, {'metadata': {'group': 8}, 'id': 'Prouvaire', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Prouvaire', 'age': 8}}, {'metadata': {'group': 8},
            'id': 'Feuilly', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Feuilly',
            'age': 7}}, {'metadata': {'group': 8}, 'id': 'Courfeyrac', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Courfeyrac', 'age': 6}}, {'metadata': {'group': 8},
            'id': 'Bahorel', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Bahorel',
            'age': 18}}, {'metadata': {'group': 8}, 'id': 'Bossuet', 'label': 'Person', 'type':
            'logical', 'properties': {'name': 'Bossuet', 'age': 17}}, {'metadata': {'group': 8}, 'id':
            'Joly', 'label': 'Person', 'type': 'logical', 'properties': {'name': 'Joly', 'age': 16}},
            {'metadata': {'group': 8}, 'id': 'Grantaire', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Grantaire', 'age': 15}}, {'metadata': {'group': 9}, 'id':
            'MotherPlutarch', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'MotherPlutarch', 'age': 25}}, {'metadata': {'group': 4}, 'id': 'Gueulemer', 'label':
            'Person', 'type': 'logical', 'properties': {'name': 'Gueulemer', 'age': 27}}, {'metadata':
            {'group': 4}, 'id': 'Babet', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Babet', 'age': 29}}, {'metadata': {'group': 4}, 'id': 'Claquesous', 'label': 'Person',
            'type': 'logical', 'properties': {'name': 'Claquesous', 'age': 30}}, {'metadata':
            {'group': 4}, 'id': 'Montparnasse', 'label': 'Person', 'type': 'logical', 'properties':
            {'name': 'Montparnasse', 'age': 60}}, {'metadata': {'group': 5}, 'id': 'Toussaint',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Toussaint', 'age': 68}},
            {'metadata': {'group': 10}, 'id': 'Child1', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Child1', 'age': 8}}, {'metadata': {'group': 10}, 'id': 'Child2',
            'label': 'Person', 'type': 'logical', 'properties': {'name': 'Child2', 'age': 8}},
            {'metadata': {'group': 4}, 'id': 'Brujon', 'label': 'Person', 'type': 'logical',
            'properties': {'name': 'Brujon', 'age': 28}}, {'metadata': {'group': 8}, 'id':
            'Mme.Hucheloup', 'label': 'Person', 'type': 'logical', 'properties': {'name':
            'Mme.Hucheloup', 'age': 78}}], 'edges': [{'type': 'logicalRel', 'label': 'Know', 'source':
            'Napoleon', 'target': 'Myriel', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Mlle.Baptistine', 'target': 'Myriel', 'metadata': {'value': 8}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Mme.Magloire', 'target': 'Myriel',
            'metadata': {'value': 10}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mme.Magloire', 'target': 'Mlle.Baptistine', 'metadata': {'value': 6}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'CountessdeLo', 'target': 'Myriel', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Geborand', 'target':
            'Myriel', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Champtercier', 'target': 'Myriel', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Cravatte', 'target': 'Myriel', 'metadata': {'value': 1}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Count', 'target': 'Myriel', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'OldMan', 'target':
            'Myriel', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Valjean', 'target': 'Labarre', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Valjean', 'target': 'Mme.Magloire', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Valjean', 'target': 'Mlle.Baptistine',
            'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Valjean',
            'target': 'Myriel', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Marguerite', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Mme.deR', 'target': 'Valjean', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Isabeau', 'target':
            'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Gervais', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Listolier', 'target': 'Tholomyes', 'metadata': {'value': 4}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Fameuil', 'target': 'Tholomyes', 'metadata':
            {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Fameuil', 'target':
            'Listolier', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Blacheville', 'target': 'Tholomyes', 'metadata': {'value': 4}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Blacheville', 'target': 'Listolier', 'metadata': {'value':
            4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Blacheville', 'target': 'Fameuil',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Favourite',
            'target': 'Tholomyes', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Favourite', 'target': 'Listolier', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Favourite', 'target': 'Fameuil', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Favourite', 'target':
            'Blacheville', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Dahlia', 'target': 'Tholomyes', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Dahlia', 'target': 'Listolier', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Dahlia', 'target':
            'Fameuil', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Dahlia', 'target': 'Blacheville', 'metadata': {'value': 3}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Dahlia', 'target': 'Favourite', 'metadata': {'value': 5}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Zephine', 'target': 'Tholomyes',
            'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Zephine',
            'target': 'Listolier', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Zephine', 'target': 'Fameuil', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Zephine', 'target': 'Blacheville', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Zephine', 'target':
            'Favourite', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Zephine', 'target': 'Dahlia', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Fantine', 'target': 'Tholomyes', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Fantine', 'target': 'Listolier', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Fantine', 'target':
            'Fameuil', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Fantine', 'target': 'Blacheville', 'metadata': {'value': 3}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Fantine', 'target': 'Favourite', 'metadata': {'value': 4}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Fantine', 'target': 'Dahlia',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Fantine',
            'target': 'Zephine', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Fantine', 'target': 'Marguerite', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Fantine', 'target': 'Valjean', 'metadata':
            {'value': 9}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Mme.Thenardier',
            'target': 'Fantine', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Mme.Thenardier', 'target': 'Valjean', 'metadata': {'value': 7}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Thenardier', 'target': 'Mme.Thenardier',
            'metadata': {'value': 13}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Thenardier', 'target': 'Fantine', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Thenardier', 'target': 'Valjean', 'metadata': {'value': 12}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Cosette', 'target': 'Mme.Thenardier',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Cosette',
            'target': 'Valjean', 'metadata': {'value': 31}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Cosette', 'target': 'Tholomyes', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Cosette', 'target': 'Thenardier', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Javert', 'target':
            'Valjean', 'metadata': {'value': 17}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Javert', 'target': 'Fantine', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Javert', 'target': 'Thenardier', 'metadata': {'value': 5}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Javert', 'target': 'Mme.Thenardier', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Javert', 'target':
            'Cosette', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Fauchelevent', 'target': 'Valjean', 'metadata': {'value': 8}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Fauchelevent', 'target': 'Javert', 'metadata': {'value': 1}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Bamatabois', 'target': 'Fantine',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bamatabois',
            'target': 'Javert', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Bamatabois', 'target': 'Valjean', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Perpetue', 'target': 'Fantine', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Simplice', 'target':
            'Perpetue', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Simplice', 'target': 'Valjean', 'metadata': {'value': 3}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Simplice', 'target': 'Fantine', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Simplice', 'target': 'Javert',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Scaufflaire', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Woman1', 'target': 'Valjean', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Woman1', 'target': 'Javert',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Judge',
            'target': 'Valjean', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Judge', 'target': 'Bamatabois', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Champmathieu', 'target': 'Valjean', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Champmathieu', 'target':
            'Judge', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Champmathieu', 'target': 'Bamatabois', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Brevet', 'target': 'Judge', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Brevet', 'target': 'Champmathieu',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Brevet',
            'target': 'Valjean', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Brevet', 'target': 'Bamatabois', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Chenildieu', 'target': 'Judge', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Chenildieu', 'target':
            'Champmathieu', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Chenildieu', 'target': 'Brevet', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Chenildieu', 'target': 'Valjean', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Chenildieu', 'target':
            'Bamatabois', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Cochepaille', 'target': 'Judge', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Cochepaille', 'target': 'Champmathieu', 'metadata': {'value':
            2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Cochepaille', 'target': 'Brevet',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Cochepaille', 'target': 'Chenildieu', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Cochepaille', 'target': 'Valjean', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Cochepaille', 'target': 'Bamatabois',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Pontmercy',
            'target': 'Thenardier', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Boulatruelle', 'target': 'Thenardier', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Eponine', 'target': 'Mme.Thenardier',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Eponine',
            'target': 'Thenardier', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Anzelma', 'target': 'Eponine', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Anzelma', 'target': 'Thenardier', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Anzelma', 'target':
            'Mme.Thenardier', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Woman2', 'target': 'Valjean', 'metadata': {'value': 3}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Woman2', 'target': 'Cosette', 'metadata': {'value': 1}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Woman2', 'target': 'Javert',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'MotherInnocent', 'target': 'Fauchelevent', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'MotherInnocent', 'target': 'Valjean',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gribier',
            'target': 'Fauchelevent', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Mme.Burgon', 'target': 'Jondrette', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Gavroche', 'target': 'Mme.Burgon', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gavroche', 'target':
            'Thenardier', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Gavroche', 'target': 'Javert', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Gavroche', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Gillenormand', 'target': 'Cosette', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gillenormand', 'target':
            'Valjean', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Magnon', 'target': 'Gillenormand', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Magnon', 'target': 'Mme.Thenardier', 'metadata': {'value':
            1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Mlle.Gillenormand', 'target':
            'Gillenormand', 'metadata': {'value': 9}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Mlle.Gillenormand', 'target': 'Cosette', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Mlle.Gillenormand', 'target': 'Valjean',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mme.Pontmercy', 'target': 'Mlle.Gillenormand', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Mme.Pontmercy', 'target': 'Pontmercy',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mlle.Vaubois', 'target': 'Mlle.Gillenormand', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Lt.Gillenormand', 'target': 'Mlle.Gillenormand',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Lt.Gillenormand', 'target': 'Gillenormand', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Lt.Gillenormand', 'target': 'Cosette',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Marius',
            'target': 'Mlle.Gillenormand', 'metadata': {'value': 6}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Marius', 'target': 'Gillenormand', 'metadata': {'value': 12}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Marius', 'target': 'Pontmercy', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Marius', 'target':
            'Lt.Gillenormand', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Marius', 'target': 'Cosette', 'metadata': {'value': 21}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Marius', 'target': 'Valjean', 'metadata':
            {'value': 19}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Marius', 'target':
            'Tholomyes', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Marius', 'target': 'Thenardier', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Marius', 'target': 'Eponine', 'metadata': {'value': 5}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Marius', 'target': 'Gavroche',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'BaronessT',
            'target': 'Gillenormand', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'BaronessT', 'target': 'Marius', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Mabeuf', 'target': 'Marius', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Mabeuf', 'target':
            'Eponine', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mabeuf', 'target': 'Gavroche', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Enjolras', 'target': 'Marius', 'metadata': {'value': 7}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Enjolras', 'target': 'Gavroche', 'metadata':
            {'value': 7}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Enjolras', 'target':
            'Javert', 'metadata': {'value': 6}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Enjolras', 'target': 'Mabeuf', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Enjolras', 'target': 'Valjean', 'metadata': {'value': 4}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Combeferre', 'target': 'Enjolras', 'metadata':
            {'value': 15}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Combeferre', 'target':
            'Marius', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Combeferre', 'target': 'Gavroche', 'metadata': {'value': 6}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Combeferre', 'target': 'Mabeuf', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Prouvaire', 'target': 'Gavroche',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Prouvaire',
            'target': 'Enjolras', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Prouvaire', 'target': 'Combeferre', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Feuilly', 'target': 'Gavroche', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Feuilly', 'target':
            'Enjolras', 'metadata': {'value': 6}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Feuilly', 'target': 'Prouvaire', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Feuilly', 'target': 'Combeferre', 'metadata': {'value': 5}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Feuilly', 'target': 'Mabeuf',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Feuilly',
            'target': 'Marius', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Courfeyrac', 'target': 'Marius', 'metadata': {'value': 9}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Courfeyrac', 'target': 'Enjolras', 'metadata':
            {'value': 17}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Courfeyrac', 'target':
            'Combeferre', 'metadata': {'value': 13}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Courfeyrac', 'target': 'Gavroche', 'metadata': {'value': 7}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Courfeyrac', 'target': 'Mabeuf', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Courfeyrac', 'target':
            'Eponine', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Courfeyrac', 'target': 'Feuilly', 'metadata': {'value': 6}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Courfeyrac', 'target': 'Prouvaire', 'metadata': {'value': 3}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Bahorel', 'target': 'Combeferre',
            'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bahorel',
            'target': 'Gavroche', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Bahorel', 'target': 'Courfeyrac', 'metadata': {'value': 6}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Bahorel', 'target': 'Mabeuf', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bahorel', 'target':
            'Enjolras', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Bahorel', 'target': 'Feuilly', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Bahorel', 'target': 'Prouvaire', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Bahorel', 'target': 'Marius', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bossuet', 'target':
            'Marius', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Bossuet', 'target': 'Courfeyrac', 'metadata': {'value': 12}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Bossuet', 'target': 'Gavroche', 'metadata': {'value': 5}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Bossuet', 'target': 'Bahorel',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bossuet',
            'target': 'Enjolras', 'metadata': {'value': 10}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Bossuet', 'target': 'Feuilly', 'metadata': {'value': 6}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Bossuet', 'target': 'Prouvaire', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Bossuet', 'target':
            'Combeferre', 'metadata': {'value': 9}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Bossuet', 'target': 'Mabeuf', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Bossuet', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Joly', 'target': 'Bahorel', 'metadata':
            {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Joly', 'target':
            'Bossuet', 'metadata': {'value': 7}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Joly', 'target': 'Gavroche', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Joly', 'target': 'Courfeyrac', 'metadata': {'value': 5}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Joly', 'target': 'Enjolras', 'metadata':
            {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Joly', 'target':
            'Feuilly', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Joly', 'target': 'Prouvaire', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Joly', 'target': 'Combeferre', 'metadata': {'value': 5}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Joly', 'target': 'Mabeuf', 'metadata': {'value':
            1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Joly', 'target': 'Marius',
            'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Grantaire',
            'target': 'Bossuet', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Grantaire', 'target': 'Enjolras', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Grantaire', 'target': 'Combeferre', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Grantaire', 'target':
            'Courfeyrac', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Grantaire', 'target': 'Joly', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Grantaire', 'target': 'Gavroche', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Grantaire', 'target': 'Bahorel', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Grantaire', 'target':
            'Feuilly', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Grantaire', 'target': 'Prouvaire', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'MotherPlutarch', 'target': 'Mabeuf', 'metadata': {'value':
            3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gueulemer', 'target':
            'Thenardier', 'metadata': {'value': 5}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Gueulemer', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Gueulemer', 'target': 'Mme.Thenardier', 'metadata': {'value':
            1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gueulemer', 'target': 'Javert',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Gueulemer',
            'target': 'Gavroche', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Gueulemer', 'target': 'Eponine', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Babet', 'target': 'Thenardier', 'metadata':
            {'value': 6}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Babet', 'target':
            'Gueulemer', 'metadata': {'value': 6}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Babet', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Babet', 'target': 'Mme.Thenardier', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Babet', 'target': 'Javert', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Babet', 'target':
            'Gavroche', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Babet', 'target': 'Eponine', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Claquesous', 'target': 'Thenardier', 'metadata': {'value': 4}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Claquesous', 'target': 'Babet',
            'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Claquesous',
            'target': 'Gueulemer', 'metadata': {'value': 4}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Claquesous', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Claquesous', 'target': 'Mme.Thenardier',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Claquesous',
            'target': 'Javert', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Claquesous', 'target': 'Eponine', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Claquesous', 'target': 'Enjolras', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Montparnasse', 'target':
            'Javert', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Montparnasse', 'target': 'Babet', 'metadata': {'value': 2}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Montparnasse', 'target': 'Gueulemer', 'metadata': {'value':
            2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Montparnasse', 'target':
            'Claquesous', 'metadata': {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Montparnasse', 'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Montparnasse', 'target': 'Gavroche', 'metadata': {'value':
            1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Montparnasse', 'target':
            'Eponine', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Montparnasse', 'target': 'Thenardier', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Toussaint', 'target': 'Cosette', 'metadata': {'value': 2}},
            {'type': 'logicalRel', 'label': 'Know', 'source': 'Toussaint', 'target': 'Javert',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Toussaint',
            'target': 'Valjean', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Child1', 'target': 'Gavroche', 'metadata': {'value': 2}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Child2', 'target': 'Gavroche', 'metadata':
            {'value': 2}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Child2', 'target':
            'Child1', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Brujon', 'target': 'Babet', 'metadata': {'value': 3}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Brujon', 'target': 'Gueulemer', 'metadata': {'value': 3}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Brujon', 'target': 'Thenardier', 'metadata':
            {'value': 3}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Brujon', 'target':
            'Gavroche', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Brujon', 'target': 'Eponine', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label':
            'Know', 'source': 'Brujon', 'target': 'Claquesous', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Brujon', 'target': 'Montparnasse', 'metadata':
            {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Mme.Hucheloup',
            'target': 'Bossuet', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know',
            'source': 'Mme.Hucheloup', 'target': 'Joly', 'metadata': {'value': 1}}, {'type':
            'logicalRel', 'label': 'Know', 'source': 'Mme.Hucheloup', 'target': 'Grantaire',
            'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mme.Hucheloup', 'target': 'Bahorel', 'metadata': {'value': 1}}, {'type': 'logicalRel',
            'label': 'Know', 'source': 'Mme.Hucheloup', 'target': 'Courfeyrac', 'metadata': {'value':
            1}}, {'type': 'logicalRel', 'label': 'Know', 'source': 'Mme.Hucheloup', 'target':
            'Gavroche', 'metadata': {'value': 1}}, {'type': 'logicalRel', 'label': 'Know', 'source':
            'Mme.Hucheloup', 'target': 'Enjolras', 'metadata': {'value': 1}}]}.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx2.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Any | Error | PostLoadOntologyIdGraphLoadResponse401Type1 | Error | PostLoadOntologyIdGraphLoadResponse403Type1 | Error | PostLoadOntologyIdGraphLoadResponse404Type1 | Error | PostLoadOntologyIdGraphLoadResponse500Type1
     """


    return (await asyncio_detailed(
        id=id,
client=client,
body=body,
directive=directive,

    )).parsed
