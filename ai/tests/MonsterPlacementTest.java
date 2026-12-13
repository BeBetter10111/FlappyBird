package game.ai;

import game.core.AssetLoader;
import game.core.DashController;
import game.core.GameEpisode;
import game.entities.Bird;
import game.entities.Monster;
import game.entities.MonsterManager;
import game.entities.Pipe;
import game.utils.AssetPaths;
import game.utils.GameConstants;

import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.List;

final class MonsterPlacementTest {
    private static final int SPAWN_TICKS =
            GameConstants.MONSTER_SPAWN_INTERVAL * GameConstants.FPS / 1000;

    public static void main(String[] args) {
        AssetLoader assets = new AssetLoader();
        BufferedImage pipeSprite = assets.loadScaledImage(AssetPaths.PIPE, 2);
        Bird bird = new Bird(assets, new DashController());
        MonsterManager monsters = new MonsterManager(assets);
        testCorridorThroughDash(pipeSprite, bird, monsters);
        testSkippedSpawns(pipeSprite, bird, monsters);
        testSeededFlights(assets);
    }

    private static void testCorridorThroughDash(BufferedImage sprite, Bird bird, MonsterManager monsters) {
        int low = GameConstants.PIPE_MAX_GAP_Y;
        int high = GameConstants.PIPE_MIN_GAP_Y;
        List<Pipe> pipes = neighboringPipes(sprite, 2000, low, 2480, high);
        Pipe previous = pipes.getFirst();
        Pipe next = pipes.get(2);

        for (int seed = 0; seed < 32; seed++) {
            tickToSpawn(monsters, pipes, bird, seed);
            check(monsters.getMonsters().size() == 1, "A valid slot must spawn an enemy");
            checkClear(monsters.getMonsters().getFirst(), previous, next, bird.width);
        }
        Monster enemy = monsters.getMonsters().getFirst();
        Rectangle initial = enemy.getBounds();
        tickToSpawn(monsters, pipes, bird, 31);
        enemy = monsters.getMonsters().getFirst();
        check(initial.equals(enemy.getBounds()), "Same seed must select the same slot");

        int offset = enemy.getX() - next.getX();
        DashController dash = new DashController();
        dash.activate();
        do {
            dash.update();
            for (Pipe pipe : pipes) {
                pipe.update(dash.getSpeedMultiplier());
            }
            monsters.update(pipes, bird.getX(), bird.width);
            check(enemy.getX() - next.getX() == offset, "Dash must keep the enemy in its slot");
            checkClear(enemy, previous, next, bird.width);
        } while (dash.isActive());
    }

    private static void testSkippedSpawns(BufferedImage sprite, Bird bird, MonsterManager monsters) {
        List<Pipe> narrow = neighboringPipes(sprite, 435, 200, 500, 250);
        tickToSpawn(monsters, narrow, bird, 42);
        check(monsters.getMonsters().isEmpty(), "A narrow segment must skip its spawn");

        List<Pipe> fullHeight = neighboringPipes(sprite, 16, 0, 496,
                GameConstants.FLOOR_Y - GameConstants.PIPE_GAP);
        tickToSpawn(monsters, fullHeight, bird, 42);
        check(monsters.getMonsters().isEmpty(), "An enemy must fit completely outside the corridor");

        List<Pipe> clear = neighboringPipes(sprite, 16, 200, 496, 250);
        monsters.update(clear, bird.getX(), bird.width);
        check(monsters.getMonsters().size() == 1, "A skipped spawn must wait for a suitable segment");
        checkClear(monsters.getMonsters().getFirst(), clear.getFirst(), clear.get(2), bird.width);
        monsters.update(clear, bird.getX(), bird.width);
        check(monsters.getMonsters().size() == 1, "New spawns must respect the interval");
    }

    private static void testSeededFlights(AssetLoader assets) {
        GameEpisode pipesOnly = new GameEpisode(assets);
        GameEpisode enemies = new GameEpisode(assets);
        for (long seed = 0; seed < 32; seed++) {
            pipesOnly.reset(seed, GameEpisode.Mode.PIPES);
            enemies.reset(seed, GameEpisode.Mode.ENEMIES);
            boolean sawEnemy = false;
            for (int tick = 0; tick < 6000; tick++) {
                GameEpisode.Observation state = pipesOnly.observe();
                boolean flap = state.gapDelta() > 65 || (state.gapDelta() > 40 && state.velocity() >= 0);
                pipesOnly.step(flap);
                enemies.step(flap);
                check(!pipesOnly.isDone() && !enemies.isDone(),
                        "The same flight must stay open with enemies on seed " + seed + " at tick " + (tick + 1));
                sawEnemy |= enemies.observe().enemyDistance() < 800;
            }
            check(sawEnemy, "Enemies must remain enabled on seed " + seed);
            check(enemies.score().getScore() == pipesOnly.score().getScore() && enemies.score().getScore() >= 40,
                    "The flight must clear the same pipes on seed " + seed);
        }
    }

    private static void tickToSpawn(MonsterManager monsters, List<Pipe> pipes, Bird bird, long seed) {
        monsters.reset();
        monsters.setSeed(seed);
        for (int tick = 0; tick < SPAWN_TICKS; tick++) {
            monsters.update(pipes, bird.getX(), bird.width);
        }
    }

    private static List<Pipe> neighboringPipes(BufferedImage sprite, int previousX, int previousTop,
                                               int nextX, int nextTop) {
        return List.of(
                new Pipe(sprite, previousX, previousTop, true),
                new Pipe(sprite, previousX, previousTop + GameConstants.PIPE_GAP, false),
                new Pipe(sprite, nextX, nextTop, true),
                new Pipe(sprite, nextX, nextTop + GameConstants.PIPE_GAP, false));
    }

    private static void checkClear(Monster enemy, Pipe previous, Pipe next, int birdWidth) {
        Rectangle bounds = enemy.getBounds();
        int top = Math.min(previous.getGapEdgeY(), next.getGapEdgeY());
        int bottom = Math.max(previous.getGapEdgeY(), next.getGapEdgeY()) + GameConstants.PIPE_GAP;
        check(bounds.x >= previous.getRightEdge() + birdWidth
                        && bounds.x + bounds.width <= next.getLeftEdge() - birdWidth,
                "The enemy must leave approach space beside both pipes");
        check(bounds.y + bounds.height <= top || bounds.y >= bottom,
                "The enemy hitbox must stay outside the entire transition between gaps");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
