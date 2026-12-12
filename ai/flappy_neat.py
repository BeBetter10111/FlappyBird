import argparse
import base64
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
BUNDLED_POLICY = ROOT / "ai" / "models" / "full.policy"
TRAIN_SEEDS = (11, 37, 73)
FULL_TRAIN_SEEDS = (5, 11, 37, 73, 117, 193, 241, 313, 439, 509, 617, 991)
TEST_SEEDS = (2111, 2222, 2333, 2444, 2555, 2666, 2777, 2888, 2999, 3110)
MODES = ("pipes", "enemies", "full")
TRAIN_TICKS = {"pipes": 13000, "enemies": 6500, "full": 6500}
MAX_TICKS = 15000
GOAL_PIPES = 100
TICKS_PER_SECOND = 120


class BridgeClosed(RuntimeError):
    def __init__(self, exit_code):
        super().__init__(f"Java simulation closed (exit code {exit_code})")
        self.exit_code = exit_code


@contextmanager
def compiled_java(entrypoint):
    with TemporaryDirectory(prefix="flappy-neat-") as classes:
        subprocess.run(
            ["javac", "-encoding", "UTF-8", "--release", "21", "-d", classes,
             "-sourcepath", str(SOURCE), str(SOURCE / (entrypoint.replace(".", "/") + ".java"))],
            cwd=ROOT, check=True,
        )
        yield classes


@contextmanager
def java_bridge(watch=False):
    with compiled_java("game.ai.TrainingBridge") as classes:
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
        y, velocity, distance, gap_delta = state[:4]
        inputs = ((y - 355) / 300, velocity / 10, distance / 400, gap_delta / 150)
        if len(network.input_nodes) == 12:
            enemy, enemy_delta, pickup, pickup_delta, kind, ammo, speed, dash = state[6:]
            inputs += (max(0, 1 - enemy / 400), enemy_delta / 150,
                       max(0, 1 - pickup / 400), pickup_delta / 150,
                       kind, ammo / 6, speed - 1, int(dash))
        return network.activate(inputs)[0] > 0.0

    return flap


def rollout(exchange, policies, seed, max_ticks=MAX_TICKS, watch=False, mode="pipes"):
    states = exchange({"reset": seed, "count": len(policies), "mode": mode})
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


def model_data(network, genome):
    return {
        "inputs": network.input_nodes,
        "outputs": network.output_nodes,
        "nodes": [
            (node, genome.nodes[node].activation, genome.nodes[node].aggregation, bias, response, links)
            for node, _, _, bias, response, links in network.node_evals
        ],
    }


def portable_policy(model):
    count = len(model["inputs"])
    if model["inputs"] != list(range(-1, -count - 1, -1)) or model["outputs"] != [0]:
        raise ValueError("Expected standard NEAT inputs and a single output")
    lines = [f"flappy-neat-v1 {count}"]
    for node, activation, aggregation, bias, response, links in model["nodes"]:
        if (activation, aggregation) != ("tanh", "sum"):
            raise ValueError("Portable NEAT policies require tanh activation and sum aggregation")
        coefficients = [node, bias, response]
        for source, weight in links:
            coefficients.extend((source, weight))
        lines.append(" ".join(map(str, coefficients)))
    return "\n".join(lines) + "\n"


def encode_policies(models):
    text = "\n".join(portable_policy(model) for model in models)
    return base64.b64encode(text.encode("ascii")).decode("ascii")


def evaluate_policies(exchange, encoded, seed, ticks, mode):
    return exchange({"evaluate": encoded, "seed": seed, "ticks": ticks, "mode": mode})


def atomic_write(path, content):
    pending = path.with_suffix(path.suffix + ".tmp")
    pending.write_text(content, encoding="utf-8")
    pending.replace(path)


class BestModel(BaseReporter):
    def __init__(self, path, mode):
        self.path = path
        self.mode = mode
        self.fitness = float("-inf")
        if path.exists():
            self.fitness = json.loads(path.read_text(encoding="utf-8"))["fitness"]

    def post_evaluate(self, config, population, species, best):
        if best.fitness <= self.fitness:
            return
        network = FeedForwardNetwork.create(best, config)
        model = model_data(network, best)
        model.update(fitness=best.fitness, mode=self.mode)
        atomic_write(self.path.with_suffix(".policy"), portable_policy(model))
        atomic_write(self.path, json.dumps(model, indent=2) + "\n")
        self.fitness = best.fitness
        print(f"Saved best model (fitness {best.fitness:.3f}) to {self.path}", flush=True)


def load_policy(model):
    if isinstance(model, Path):
        model = json.loads(model.read_text(encoding="utf-8"))
    activations = ActivationFunctionSet()
    aggregations = AggregationFunctionSet()
    nodes = [
        (node, activations.get(activation), aggregations.get(aggregation), bias, response, links)
        for node, activation, aggregation, bias, response, links in model["nodes"]
    ]
    return network_policy(FeedForwardNetwork(model["inputs"], model["outputs"], nodes))


def train(args):
    if args.resume:
        source_settings = args.resume.parent / "run.json"
        previous = (json.loads(source_settings.read_text(encoding="utf-8"))
                    if source_settings.exists() else {"mode": "pipes", "max_ticks": 3000})
        if args.mode and args.mode != previous["mode"]:
            raise ValueError("Use --warm-start to train a checkpoint in a different mode")
        mode = previous["mode"]
        max_ticks = args.max_ticks or previous["max_ticks"]
        training_seeds = tuple(previous.get("training_seeds", TRAIN_SEEDS))
        if max_ticks != previous["max_ticks"]:
            raise ValueError("Use --warm-start and a new run directory to change episode length")
    else:
        mode = args.mode or "pipes"
        max_ticks = args.max_ticks or TRAIN_TICKS[mode]
        training_seeds = FULL_TRAIN_SEEDS if mode == "full" else TRAIN_SEEDS
    run_dir = args.run_dir or (args.resume.parent if args.resume else DEFAULT_RUN.with_name(mode))
    run_dir.mkdir(parents=True, exist_ok=True)
    model_path = run_dir / "winner.json"
    settings_path = run_dir / "run.json"
    settings = {"mode": mode, "max_ticks": max_ticks, "training_seeds": list(training_seeds)}
    if settings_path.exists():
        existing = json.loads(settings_path.read_text(encoding="utf-8"))
        existing.setdefault("training_seeds", list(TRAIN_SEEDS))
        if existing != settings:
            raise ValueError(f"{run_dir} contains a different training objective")
    if not args.resume and (model_path.exists() or any(run_dir.glob("checkpoint-*"))):
        raise ValueError(f"{run_dir} already contains a run. Use --resume or choose another --run-dir.")
    if args.resume:
        population = neat.Checkpointer.restore_checkpoint(str(args.resume))
    elif args.warm_start:
        population = neat.Checkpointer.restore_checkpoint(str(args.warm_start))
        # Reuse the evolved topology and weights with the expanded observation space.
        population.config.genome_config.num_inputs = 12
        population.config.genome_config.input_keys = list(range(-1, -13, -1))
        population.species = population.config.species_set_type(
            population.config.species_set_config, population.reporters,
        )
        population.species.speciate(population.config, population.population, population.generation)
    else:
        config = neat.Config(
            neat.DefaultGenome, neat.DefaultReproduction, neat.DefaultSpeciesSet,
            neat.DefaultStagnation, str(CONFIG),
        )
        population = neat.Population(config, seed=args.seed)

    population.add_reporter(neat.StdOutReporter(False))
    population.add_reporter(BestModel(model_path, mode))
    population.add_reporter(neat.Checkpointer(1, filename_prefix=str(run_dir / "checkpoint-")))

    with java_bridge() as exchange:
        atomic_write(settings_path, json.dumps(settings, indent=2) + "\n")

        def evaluate_genomes(genomes, config):
            models = [model_data(FeedForwardNetwork.create(genome, config), genome) for _, genome in genomes]
            encoded = encode_policies(models)
            totals = [0.0] * len(models)
            for seed in training_seeds:
                for index, (score, ticks, _) in enumerate(evaluate_policies(exchange, encoded, seed, max_ticks, mode)):
                    totals[index] += score + ticks / (max_ticks + 1)
            for (_, genome), total in zip(genomes, totals):
                genome.fitness = total / len(training_seeds)

        population.run(evaluate_genomes, args.generations)


def heuristic(state):
    _, velocity, _, gap_delta = state[:4]
    # Flap below the midpoint so the upward arc stays inside the gap.
    return gap_delta > 65 or (gap_delta > 40 and velocity >= 0)


def model_path(args):
    path = args.model or DEFAULT_RUN.with_name(args.mode or "pipes") / "winner.json"
    if args.model is None and not path.exists() and args.mode in (None, "pipes"):
        path = DEFAULT_RUN / "winner.json"
    return path


def evaluate(args):
    path = model_path(args)
    if args.mode == "full" and args.model is None and not path.is_file():
        path = BUNDLED_POLICY
    if path.suffix == ".policy":
        mode = args.mode or "full"
        encoded = base64.b64encode(path.read_bytes()).decode("ascii")
    else:
        model = json.loads(path.read_text(encoding="utf-8"))
        mode = args.mode or model.get("mode", "pipes")
        encoded = encode_policies([model])
    outcomes = []
    print(f"Mode: {mode} | tick limit: {args.max_ticks}")
    print(f"{'Seed':>6} {'NEAT':>7} {'Ticks':>7} {'End':>10} {'Random':>7} {'Rule':>7}")
    with java_bridge() as exchange:
        for seed in TEST_SEEDS:
            rng = random.Random(seed)
            [(score, ticks, done)] = evaluate_policies(exchange, encoded, seed, args.max_ticks, mode)
            (random_result, rule_result) = rollout(
                exchange, [lambda state: rng.random() < 1 / 28, heuristic], seed, args.max_ticks, mode=mode,
            )
            outcomes.append(score)
            reason = "collision" if done else "tick limit"
            print(f"{seed:>6} {score:>7} {ticks:>7} {reason:>10} {random_result[0]:>7} {rule_result[0]:>7}")
    print(f"NEAT mean: {sum(outcomes) / len(outcomes):.1f} pipes; best: {max(outcomes)}.")
    if mode == "pipes":
        qualified = sum(score >= GOAL_PIPES for score in outcomes)
        print(f"NEAT cleared at least {GOAL_PIPES} pipes on {qualified}/{len(TEST_SEEDS)} seeds (goal: 8/10).")


def watch(args):
    model = json.loads(model_path(args).read_text(encoding="utf-8"))
    mode = args.mode or model.get("mode", "pipes")
    policy = load_policy(model)
    with java_bridge(watch=True) as exchange:
        try:
            [(score, ticks)] = rollout(exchange, [policy], args.seed, args.max_ticks, watch=True, mode=mode)
        except BridgeClosed as error:
            if error.exit_code == 0:
                return
            raise
        print(f"NEAT passed {score} pipes in {ticks} ticks (seed {args.seed}).", flush=True)
        time.sleep(2)


def duel(args):
    model = args.model or DEFAULT_RUN.with_name("full") / "winner.policy"
    if args.model is None and not model.is_file():
        model = BUNDLED_POLICY
    if not model.is_file():
        raise ValueError(f"Missing policy {model}. Train in full mode or supply --model.")
    with compiled_java("game.Main") as classes:
        subprocess.run(
            ["java", "-cp", classes, "game.Main", "--duel", str(model.resolve()),
             str(args.seed), str(args.max_ticks)], cwd=ROOT, check=True,
        )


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
    training.add_argument("--mode", choices=MODES)
    training.add_argument("--max-ticks", type=positive_int)
    restore = training.add_mutually_exclusive_group()
    restore.add_argument("--resume", type=Path, help="continue a checkpoint from a trusted run")
    restore.add_argument("--warm-start", type=Path, help="reuse a trusted checkpoint for a new objective")
    training.set_defaults(handler=train)
    evaluation = commands.add_parser("evaluate", help="Compare the winner and baselines on held-out levels")
    evaluation.add_argument("--model", type=Path, help="path to a winner.json or winner.policy file")
    evaluation.add_argument("--mode", choices=MODES)
    evaluation.add_argument("--max-ticks", type=positive_int, default=MAX_TICKS)
    evaluation.set_defaults(handler=evaluate)
    demo = commands.add_parser("watch", help="Watch the trained agent play in Swing")
    demo.add_argument("--model", type=Path)
    demo.add_argument("--mode", choices=MODES)
    demo.add_argument("--seed", type=int, default=TEST_SEEDS[0])
    demo.add_argument("--max-ticks", type=positive_int, default=3000)
    demo.set_defaults(handler=watch)
    match = commands.add_parser("duel", help="Play a side-by-side Swing match against the trained agent")
    match.add_argument("--model", type=Path, help="path to a winner.policy file")
    match.add_argument("--seed", type=int, default=TEST_SEEDS[0])
    match.add_argument("--max-ticks", type=positive_int, default=MAX_TICKS)
    match.set_defaults(handler=duel)
    args = parser.parse_args()
    try:
        args.handler(args)
    except (OSError, ValueError, RuntimeError, subprocess.CalledProcessError) as error:
        parser.exit(1, f"Error: {error}\n")
    except KeyboardInterrupt:
        parser.exit(130, "\nInterrupted.\n")


if __name__ == "__main__":
    main()
