from enum import StrEnum

class OntologyPropertySearchTypeItem(StrEnum):
    EXACT = "exact"
    FULL = "full"
    NGRAM = "ngram"
    NONE = "none"
    PREFIX = "prefix"
    RANGE = "range"
    SUFFIX = "suffix"

    def __str__(self) -> str:
        return str(self.value)
