from enum import StrEnum

class MaterializedStatusStatus(StrEnum):
    FAILED = "failed"
    FINISHED = "finished"
    NONE = "none"
    RUNNING = "running"
    STOPPED = "stopped"
    UNKNOWN = "unknown"

    def __str__(self) -> str:
        return str(self.value)
