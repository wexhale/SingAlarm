"""Effective singing time for one ordered replay, in recording milliseconds."""


class EffectiveTimer:
    def __init__(self, target_ms=10000):
        if type(target_ms) is not int or target_ms <= 0:
            raise ValueError("target_ms must be a positive integer")
        self.target_ms = target_ms
        self.total_ms = 0
        self.unlocked_at_ms = None
        self._processed_until = 0

    def update(self, start_ms: int, end_ms: int, valid: bool) -> int:
        if type(start_ms) is not int or type(end_ms) is not int or not 0 <= start_ms <= end_ms:
            raise ValueError("invalid recording interval")
        if type(valid) is not bool:
            raise ValueError("valid must be a boolean")
        start = max(start_ms, self._processed_until)
        self._processed_until = max(end_ms, self._processed_until)
        if not valid or start >= end_ms or self.unlocked_at_ms is not None:
            return 0
        gained = min(end_ms - start, self.target_ms - self.total_ms)
        self.total_ms += gained
        if self.total_ms == self.target_ms:
            self.unlocked_at_ms = start + gained
        return gained
