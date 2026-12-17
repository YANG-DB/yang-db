from enum import StrEnum

class ListApiKeysResponse200ItemRole(StrEnum):
    ADMIN = "admin"
    READ = "read"

    def __str__(self) -> str:
        return str(self.value)
