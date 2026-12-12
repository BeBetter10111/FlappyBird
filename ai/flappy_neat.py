import argparse
from contextlib import contextmanager
import json
from pathlib import Path
import random
import subprocess
from tempfile import TemporaryDirectory
import time

import neat
from neat.activations import ActivationFunctionSet
from neat.aggregations import AggregationFunctionSet
from neat.nn import FeedForwardNetwork
from neat.reporting import BaseReporter


ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "FlappyBird_Skeleton" / "src"
CONFIG = Path(__file__).with_name("neat.ini")
DEFAULT_RUN = ROOT / "out" / "neat" / "run"
TRAIN_SEEDS = (11, 37, 73)
TEST_SEEDS = (101, 202, 303, 404, 505)
MAX_TICKS = 3000
GOAL_PIPES = 20
TICKS_PER_SECOND = 120


class BridgeClosed(RuntimeError):
    def __init__(self, exit_code):
        super().__init__(f"Java simulation closed (exit code {exit_code})")
        self.exit_code = exit_code


@contextmanager
def java_bridge(watch=False):
    with TemporaryDirectory(prefix="flappy-neat-") as classes:
        subprocess.run(
            ["javac", "-encoding", "UTF-8", "--release", "21", "-d", classes,
             "-sourcepath", str(SOURCE), str(SOURCE / "game/ai/TrainingBridge.java")],
            cwd=ROOT, check=True,
        )
        command = ["java"]
        if not watch:
            command.append("-Djava.awt.headless=true")
        command.extend(["-cp", classes, "game.ai.TrainingBridge"])
        if watch:
            command.append("--watch")
        with subprocess.Popen(
            command, cwd=ROOT, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
            text=True, encoding="utf-8",
        ) as process:
            def exchange(request):
                try:
                    process.stdin.write(json.dumps(request) + "\n")
                    process.stdin.flush()
                except OSError as error:
                    raise BridgeClosed(process.wait(timeout=5)) from error
                response = process.stdout.readline()
                if not response:
                    raise BridgeClosed(process.wait(timeout=5))
                value = json.loads(response)
                if isinstance(value, dict):
                    raise RuntimeError(value["error"])
                return value

            try:
                yield exchange
            finally:
                try:
                    process.stdin.close()
                except OSError:
                    pass
                try:
                    process.wait(timeout=5)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait()


def network_policy(network):
    def flap(state):
        y, velocity, distance, gap_delta, _, _ = state
        inputs = ((y - 355) / 300, velocity / 10, distance / 400, gap_delta / 150)
        return network.activate(inputs)[0] > 0.0

    return flap


def rollout(exchange, policies, seed, max_ticks=MAX_TICKS, watch=False):
    states = exchange({"reset": seed, "count": len(policies)})
    results = [(0, 0)] * len(policies)
    remaining = len(policies)
    start = time.monotonic()
    for tick in range(1, max_ticks + 1):
        actions = "".join(
            "1" if state is not None and not state[5] and policy(state) else "0"
            for policy, state in zip(policies, states)
        )
        states = exchange({"step": actions})
        for index, state in enumerate(states):
            if state is not None:
                results[index] = (state[4], tick)
                if state[5]:
                    remaining -= 1
        if remaining == 0:
            break
        if watch:
            delay = start + tick / TICKS_PER_SECOND - time.monotonic()
            if delay > 0:
                time.sleep(delay)
    return results


class BestModel(BaseReporter):
    def __init__(self, path):
        self.path = path
        self.fitness = float("-inf")
        if path.exists():
            self.fitness = json.loads(path.read_text(encoding="utf-8"))["fitness"]

    def post_evaluate(self, config, population, species, best):
        if best.fitness <= self.fitness:
            return
        network = FeedForwardNetwork.create(best, config)
        model = {
            "fitness": best.fitness,
            "inputs": network.input_nodes,
            "outputs": network.output_nodes,
            "nodes": [
                (node, best.nodes[node].activation, best.nodes[node].aggregation, bias, response, links)
                for node, _, _, bias, response, links in network.node_evals
            ],
        }
        pending = self.path.with_suffix(".tmp")
        pending.write_text(json.dumps(model, indent=2) + "\n", encoding="utf-8")
        pending.replace(self.path)
        self.fitness = best.fitness
        print(f"Saved best model (fitness {best.fitness:.3f}) to {self.path}", flush=True)


def load_policy(path):
    model = json.loads(path.read_text(encoding="utf-8"))
    activations = ActivationFunctionSet()
    aggregations = AggregationFunctionSet()
    nodes = [
        (node, activations.get(activation), aggregations.get(aggregation), bias, response, links)
        for node, activation, aggregation, bias, response, links in model["nodes"]
    ]
    return network_policy(FeedForwardNetwork(model["inputs"], model["outputs"], nodes))


def train(args):
    run_dir = args.run_dir or (args.resume.parent if args.resume else DEFAULT_RUN)
    run_dir.mkdir(parents=True, exist_ok=True)
    model_path = run_dir / "winner.json"
    if args.resume:
        population = neat.Checkpointer.restore_checkpoint(str(args.resume))
    else:
        if model_path.exists() or any(run_dir.glob("checkpoint-*")):
            raise ValueError(f"{run_dir} already contains a run. Use --resume or choose another --run-dir.")
        config = neat.Config(
            neat.DefaultGenome, neat.DefaultReproduction, neat.DefaultSpeciesSet,
            neat.DefaultStagnation, str(CONFIG),
        )
        population = neat.Population(config, seed=args.seed)

    population.add_reporter(neat.StdOutReporter(False))
    population.add_reporter(BestModel(model_path))
    population.add_reporter(neat.Checkpointer(1, filename_prefix=str(run_dir / "checkpoint-")))

    with java_bridge() as exchange:
        def evaluate_genomes(genomes, config):
            policies = [network_policy(FeedForwardNetwork.create(genome, config)) for _, genome in genomes]
            totals = [0.0] * len(policies)
            for seed in TRAIN_SEEDS:
                for index, (score, ticks) in enumerate(rollout(exchange, policies, seed)):
                    totals[index] += score + ticks / (MAX_TICKS + 1)
            for (_, genome), total in zip(genomes, totals):
                genome.fitness = total / len(TRAIN_SEEDS)

        population.run(evaluate_genomes, args.generations)


def heuristic(state):
    _, velocity, _, gap_delta, _, _ = state
    # Flap below the midpoint so the upward arc stays inside the gap.
    return gap_delta > 65 or (gap_delta > 40 and velocity >= 0)


def evaluate(args):
    policy = load_policy(args.model)
    outcomes = []
    print(f"{'Seed':>6} {'NEAT':>7} {'Random':>7} {'Rule':>7}")
    with java_bridge() as exchange:
        for seed in TEST_SEEDS:
            rng = random.Random(seed)
            policies = [policy, lambda state: rng.random() < 1 / 28, heuristic]
            scores = [score for score, _ in rollout(exchange, policies, seed)]
            outcomes.append(scores[0])
            print(f"{seed:>6} {scores[0]:>7} {scores[1]:>7} {scores[2]:>7}")
    qualified = sum(score >= GOAL_PIPES for score in outcomes)
    print(f"NEAT passed at least {GOAL_PIPES} pipes on {qualified}/{len(TEST_SEEDS)} held-out seeds (goal: 4/5).")


def watch(args):
    policy = load_policy(args.model)
    with java_bridge(watch=True) as exchange:
        try:
            [(score, ticks)] = rollout(exchange, [policy], args.seed, args.max_ticks, watch=True)
        except BridgeClosed as error:
            if error.exit_code == 0:
                return
            raise
        print(f"NEAT passed {score} pipes in {ticks} ticks (seed {args.seed}).", flush=True)
        time.sleep(2)


def positive_int(value):
    number = int(value)
    if number < 1:
        raise argparse.ArgumentTypeError("must be positive")
    return number


def main():
    parser = argparse.ArgumentParser(description="Train a NEAT agent against the Java game.")
    commands = parser.add_subparsers(dest="command", required=True)
    training = commands.add_parser("train", help="Evolve a NEAT population")
    training.add_argument("--generations", type=positive_int, default=15)
    training.add_argument("--seed", type=int, default=7, help="evolution seed for a new run")
    training.add_argument("--run-dir", type=Path)
    training.add_argument("--resume", type=Path, help="restore a checkpoint from a trusted run")
    training.set_defaults(handler=train)
    evaluation = commands.add_parser("evaluate", help="Compare the winner and baselines on held-out levels")
    evaluation.add_argument("--model", type=Path, default=DEFAULT_RUN / "winner.json")
    evaluation.set_defaults(handler=evaluate)
    demo = commands.add_parser("watch", help="Watch the trained agent play in Swing")
    demo.add_argument("--model", type=Path, default=DEFAULT_RUN / "winner.json")
    demo.add_argument("--seed", type=int, default=TEST_SEEDS[0])
    demo.add_argument("--max-ticks", type=positive_int, default=MAX_TICKS)
    demo.set_defaults(handler=watch)
    args = parser.parse_args()
    try:
        args.handler(args)
    except (OSError, ValueError, RuntimeError, subprocess.CalledProcessError) as error:
        parser.exit(1, f"Error: {error}\n")
    except KeyboardInterrupt:
        parser.exit(130, "\nInterrupted.\n")


if __name__ == "__main__":
    main()
