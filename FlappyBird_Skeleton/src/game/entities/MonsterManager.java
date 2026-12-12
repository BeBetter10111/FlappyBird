package game.entities;

import game.core.AssetLoader;
import game.core.Resettable;
import game.core.SpriteCleaner;
import game.rendering.Renderable;
import game.utils.AssetPaths;
import game.utils.GameConstants;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class MonsterManager implements Renderable, Resettable {
    private static final int SPAWN_INTERVAL_TICKS =
            GameConstants.MONSTER_SPAWN_INTERVAL * GameConstants.FPS / 1000;

    private final List<Monster> monsters = new ArrayList<>();
    private final BufferedImage sprite;
    private final Random random = new Random();
    private int spawnTicks;

    public MonsterManager(AssetLoader loader) {
        sprite = SpriteCleaner.removeLightBackground(loader.loadScaledImage(AssetPaths.MONSTER, 2));
    }

    public void update(List<Pipe> pipes, int birdX, int birdWidth) {
        if (spawnTicks < SPAWN_INTERVAL_TICKS) {
            spawnTicks++;
        }
        if (spawnTicks == SPAWN_INTERVAL_TICKS && spawnBetweenPipes(pipes, birdX, birdWidth)) {
            spawnTicks = 0;
        }
        monsters.removeIf(monster -> !monster.isAlive() || monster.isOffScreen());
    }

    private boolean spawnBetweenPipes(List<Pipe> pipes, int birdX, int birdWidth) {
        Pipe next = null;
        for (int index = pipes.size() - 1; index >= 0; index--) {
            Pipe previous = pipes.get(index);
            if (!previous.isTopPipe()) {
                continue;
            }
            if (next != null && trySpawn(previous, next, birdX, birdWidth)) {
                return true;
            }
            next = previous;
        }
        return false;
    }

    private boolean trySpawn(Pipe previous, Pipe next, int birdX, int birdWidth) {
        int minX = Math.max(previous.getRightEdge() + birdWidth, birdX + 3 * birdWidth);
        int x = next.getLeftEdge() - birdWidth - sprite.getWidth();
        if (x < minX) {
            return false;
        }

        // Keep the full vertical transition between the two openings clear.
        int corridorTop = Math.min(previous.getGapEdgeY(), next.getGapEdgeY());
        int corridorBottom = Math.max(previous.getGapEdgeY(), next.getGapEdgeY()) + GameConstants.PIPE_GAP;
        int above = Math.max(0, corridorTop - sprite.getHeight() + 1);
        int below = Math.max(0, GameConstants.FLOOR_Y - corridorBottom - sprite.getHeight() + 1);
        if (above + below == 0) {
            return false;
        }
        int slot = random.nextInt(above + below);
        int y = slot < above ? slot : corridorBottom + slot - above;
        monsters.add(new Monster(sprite, next, x, y, GameConstants.MONSTER_HP));
        return true;
    }

    @Override
    public void render(Graphics2D g) {
        for (Monster monster : monsters) {
            monster.render(g);
        }
    }

    @Override
    public void reset() {
        monsters.clear();
        spawnTicks = 0;
    }

    public List<Monster> getMonsters() { return monsters; }
    public void setSeed(long seed) { random.setSeed(seed); }
}
