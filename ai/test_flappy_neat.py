from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
import unittest

from flappy_neat import (
    ROOT, SOURCE, encode_policies, evaluate_policies, heuristic, java_bridge, load_policy, rollout,
)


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

    def test_native_policy_matches_tick_by_tick_policy_in_full_mode(self):
        model = {
            "inputs": list(range(-1, -13, -1)),
            "outputs": [0],
            "nodes": [(0, "tanh", "sum", -0.3, 1.0,
                       [(-2, 1.0), (-4, 2.0), (-5, 0.04), (-8, -0.02), (-12, 0.03)])],
        }
        encoded = encode_policies([model])
        for seed in (11, 37):
            with self.subTest(seed=seed):
                [stepped] = rollout(self.exchange, [load_policy(model)], seed, 1000, mode="full")
                [(score, ticks, _)] = evaluate_policies(self.exchange, encoded, seed, 1000, "full")
                self.assertEqual(stepped, (score, ticks))

    def test_enemy_deadline_is_deterministic_and_mode_specific(self):
        def trace(mode):
            [state] = self.exchange({"reset": 11, "count": 1, "mode": mode})
            observations = []
            for _ in range(360):
                [state] = self.exchange({"step": "1" if heuristic(state) else "0"})
                observations.append(state)
            return observations

        enemies = trace("enemies")
        self.assertEqual(enemies, trace("enemies"))
        self.assertEqual(enemies[358][6], 800)
        self.assertLess(enemies[359][6], 800)
        self.assertEqual(trace("pipes")[359][6], 800)


class JavaSimulationTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        sources = Path(__file__).with_name("tests")
        classes = TemporaryDirectory(prefix="flappy-simulation-test-")
        cls.addClassCleanup(classes.cleanup)
        cls.classes = classes.name
        subprocess.run(
            ["javac", "-encoding", "UTF-8", "--release", "21", "-d", cls.classes,
             "-sourcepath", str(SOURCE), str(sources / "DuelMatchTest.java"),
             str(sources / "MonsterPlacementTest.java")],
            cwd=ROOT, check=True,
        )

    def run_java_test(self, name):
        subprocess.run(
            ["java", "-Djava.awt.headless=true", "-cp", self.classes, f"game.ai.{name}"],
            cwd=ROOT, check=True,
        )

    def test_shared_replay_and_match_result(self):
        self.run_java_test("DuelMatchTest")

    def test_monster_placement_keeps_a_flight_path_open(self):
        self.run_java_test("MonsterPlacementTest")


if __name__ == "__main__":
    unittest.main()
