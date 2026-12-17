from enum import StrEnum

class CreateApiKeyBodyRole(StrEnum):
    ADMIN = "admin"
    READ = "read"

    def __str__(self) -> str:
        return str(self.value)
