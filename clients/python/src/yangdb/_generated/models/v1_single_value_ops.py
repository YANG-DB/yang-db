from enum import StrEnum

class V1SingleValueOps(StrEnum):
    CONTAINS = "contains"
    EQ = "eq"
    FUZZY_EQ = "fuzzy eq"
    FUZZY_NE = "fuzzy ne"
    GE = "ge"
    GT = "gt"
    LE = "le"
    LT = "lt"
    MATCH = "match"
    MATCH_PHRASE = "match_phrase"
    NE = "ne"
    NOT_CONTAINS = "not contains"
    NOT_ENDS_WITH = "not ends with"
    NOT_MATCH = "not match"
    NOT_MATCH_PHRASE = "not match_phrase"
    NOT_QUERY_STRING = "not query_string"
    NOT_STARTS_WITH = "not starts with"
    QUERY_STRING = "query_string"
    STARTS_WITH = "starts with"

    def __str__(self) -> str:
        return str(self.value)
