from __future__ import annotations

from collections.abc import Mapping
from typing import Any, TypeVar, BinaryIO, TextIO, TYPE_CHECKING, Generator

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

from ..models.traversal_budget_on_breach import TraversalBudgetOnBreach
from ..types import UNSET, Unset






T = TypeVar("T", bound="TraversalBudget")



@_attrs_define
class TraversalBudget:
    """ F26: limits on this cursor's traversal. Each lowers the engine's cap (fuse.traversal.budget.*), never raises it;
    left out = the cap

        Attributes:
            max_nodes (int | Unset): Nodes reached over the cursor: starting nodes plus the far end of each relationship
                followed; per page for a plain scan (one type, no relationship)
            max_frontier (int | Unset): Nodes one hop expands, over the cursor
            max_edges_per_node (int | Unset): Relationships one hop follows from a single node
            max_paths (int | Unset): Partial paths a variable-length relationship [:T*n..m] holds at one level, over the
                cursor (engine default 100,000)
            timeout_ms (int | Unset): Time one page call may spend in the traversal
            on_breach (TraversalBudgetOnBreach | Unset): fail: refuse the call (422 on the page route) naming the budget and
                the hop; truncate: return what was found, flagged truncated. A Cypher `RETURN` with `count` is truncated unless
                the request says fail Default: TraversalBudgetOnBreach.FAIL.
     """

    max_nodes: int | Unset = UNSET
    max_frontier: int | Unset = UNSET
    max_edges_per_node: int | Unset = UNSET
    max_paths: int | Unset = UNSET
    timeout_ms: int | Unset = UNSET
    on_breach: TraversalBudgetOnBreach | Unset = TraversalBudgetOnBreach.FAIL
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)





    def to_dict(self) -> dict[str, Any]:
        max_nodes = self.max_nodes

        max_frontier = self.max_frontier

        max_edges_per_node = self.max_edges_per_node

        max_paths = self.max_paths

        timeout_ms = self.timeout_ms

        on_breach: str | Unset = UNSET
        if not isinstance(self.on_breach, Unset):
            on_breach = self.on_breach.value



        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update({
        })
        if max_nodes is not UNSET:
            field_dict["maxNodes"] = max_nodes
        if max_frontier is not UNSET:
            field_dict["maxFrontier"] = max_frontier
        if max_edges_per_node is not UNSET:
            field_dict["maxEdgesPerNode"] = max_edges_per_node
        if max_paths is not UNSET:
            field_dict["maxPaths"] = max_paths
        if timeout_ms is not UNSET:
            field_dict["timeoutMs"] = timeout_ms
        if on_breach is not UNSET:
            field_dict["onBreach"] = on_breach

        return field_dict



    @classmethod
    def from_dict(cls: type[T], src_dict: Mapping[str, Any]) -> T:
        d = dict(src_dict)
        max_nodes = d.pop("maxNodes", UNSET)

        max_frontier = d.pop("maxFrontier", UNSET)

        max_edges_per_node = d.pop("maxEdgesPerNode", UNSET)

        max_paths = d.pop("maxPaths", UNSET)

        timeout_ms = d.pop("timeoutMs", UNSET)

        _on_breach = d.pop("onBreach", UNSET)
        on_breach: TraversalBudgetOnBreach | Unset
        if isinstance(_on_breach,  Unset):
            on_breach = UNSET
        else:
            on_breach = TraversalBudgetOnBreach(_on_breach)




        traversal_budget = cls(
            max_nodes=max_nodes,
            max_frontier=max_frontier,
            max_edges_per_node=max_edges_per_node,
            max_paths=max_paths,
            timeout_ms=timeout_ms,
            on_breach=on_breach,
        )


        traversal_budget.additional_properties = d
        return traversal_budget

    @property
    def additional_keys(self) -> list[str]:
        return list(self.additional_properties.keys())

    def __getitem__(self, key: str) -> Any:
        return self.additional_properties[key]

    def __setitem__(self, key: str, value: Any) -> None:
        self.additional_properties[key] = value

    def __delitem__(self, key: str) -> None:
        del self.additional_properties[key]

    def __contains__(self, key: str) -> bool:
        return key in self.additional_properties
