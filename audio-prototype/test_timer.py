import unittest

from timer import EffectiveTimer


class EffectiveTimerTest(unittest.TestCase):
    def test_long_pause_and_exact_crossing(self):
        timer = EffectiveTimer()
        self.assertEqual(timer.update(0, 6000, True), 6000)
        self.assertEqual(timer.update(6000, 66000, False), 0)
        timer.update(66000, 69999, True)
        self.assertEqual(timer.total_ms, 9999)
        self.assertIsNone(timer.unlocked_at_ms)
        self.assertEqual(timer.update(69998, 70020, True), 1)
        self.assertEqual(timer.unlocked_at_ms, 70000)
        self.assertEqual(timer.update(69998, 70020, True), 0)

    def test_gap_duplicate_and_independent_trial(self):
        timer = EffectiveTimer()
        timer.update(100, 300, True)
        self.assertEqual(timer.update(100, 300, True), 0)
        self.assertEqual(timer.update(800, 900, True), 100)
        self.assertEqual(timer.total_ms, 300)
        self.assertEqual(EffectiveTimer().total_ms, 0)
