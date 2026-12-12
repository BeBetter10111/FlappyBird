import unittest

from flappy_neat import heuristic, java_bridge, rollout


class TrainingBridgeTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        bridge = java_bridge()
        cls.exchange = staticmethod(bridge.__enter__())
        cls.addClassCleanup(bridge.__exit__, None, None, None)

    def test_seeded_episode_is_repeatable_in_a_batch(self):
        def trace(seed, count):
            states = self.exchange({"reset": seed, "count": count})
            observations = [states[0]]
            for _ in range(180):
                action = "1" if heuristic(states[0]) else "0"
                states = self.exchange({"step": action + "0" * (count - 1)})
                observations.append(states[0])
            return observations

        single = trace(11, 1)
        self.assertEqual(single, trace(11, 2))
        self.assertNotEqual(single, trace(37, 1))

    def test_finished_episode_stops_while_other_episodes_keep_scoring(self):
        def no_flap(_state):
            return False

        with self.subTest("score and survival"):
            (still, player) = rollout(self.exchange, [no_flap, heuristic], seed=11, max_ticks=500)
            self.assertEqual(still[0], 0)
            self.assertLess(still[1], 120)
            self.assertEqual(player, (3, 500))

        with self.subTest("finished episode notification"):
            self.exchange({"reset": 11, "count": 1})
            for _ in range(120):
                [state] = self.exchange({"step": "0"})
                if state[5]:
                    break
            else:
                self.fail("The bird should hit the floor without flapping")
            self.assertEqual(self.exchange({"step": "1"}), [None])


if __name__ == "__main__":
    unittest.main()
