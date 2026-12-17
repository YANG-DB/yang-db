from enum import StrEnum

class CreateApiKeyResponse201Role(StrEnum):
    ADMIN = "admin"
    READ = "read"

    def __str__(self) -> str:
        return str(self.value)
