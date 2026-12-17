from enum import StrEnum

class GraphQLQueryRequestPlanTraceOptionsLevel(StrEnum):
    DEBUG = "debug"
    INFO = "info"
    NONE = "none"
    TRACE = "trace"
    VERBOSE = "verbose"

    def __str__(self) -> str:
        return str(self.value)
