package game.entities;

import game.core.AssetLoader;
import game.core.Resettable;
import game.core.SpriteCleaner;
import game.core.Updatable;
import game.rendering.Renderable;
import game.utils.AssetPaths;
import game.utils.GameConstants;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class MonsterManager implements Updatable, Renderable, Resettable {

    private final List<Monster> monsters = new ArrayList<>();
    private final BufferedImage sprite;
    private final Random random = new Random();
    private int spawnTicks;

    private static final int SPAWN_INTERVAL_TICKS = GameConstants.MONSTER_SPAWN_INTERVAL * GameConstants.FPS / 1000;

    public MonsterManager(AssetLoader loader) {
        this.sprite = SpriteCleaner.removeLightBackground(loader.loadScaledImage(AssetPaths.MONSTER, 2));
    }

    @Override
    public void update() {
        if (++spawnTicks >= SPAWN_INTERVAL_TICKS) {
            monsters.add(new Monster(sprite, 800, random.nextInt(400), GameConstants.MONSTER_HP));
            spawnTicks = 0;
        }

        for (Monster monster : monsters) {
            monster.update();
        }

        monsters.removeIf(monster -> !monster.isAlive() || monster.isOffScreen());      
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
