from enum import StrEnum

class ErrorBudget(StrEnum):
    MAXEDGESPERNODE = "maxEdgesPerNode"
    MAXFRONTIER = "maxFrontier"
    MAXNODES = "maxNodes"
    MAXPATHS = "maxPaths"
    SCANLIMIT = "scanLimit"
    TIMEOUTMS = "timeoutMs"

    def __str__(self) -> str:
        return str(self.value)
