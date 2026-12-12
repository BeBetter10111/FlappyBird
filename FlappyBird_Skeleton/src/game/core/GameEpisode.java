package game.core;

import game.audio.SoundPlayer;
import game.entities.Bird;
import game.entities.BulletManager;
import game.entities.Monster;
import game.entities.MonsterManager;
import game.entities.Pipe;
import game.entities.PipeFactory;
import game.entities.PipeManager;
import game.entities.PowerUpManager;
import game.utils.GameConstants;

import java.awt.Graphics2D;
import java.awt.Rectangle;

public final class GameEpisode {
    public enum Mode { PIPES, ENEMIES, FULL }

    private final Bird bird;
    private final PipeManager pipes;
    private final CollisionDetector collisions;
    private final ScoreManager score;
    private final MonsterManager monsters;
    private final BulletManager bullets;
    private final PowerUpManager powerUps;
    private final SoundPlayer sound;
    private Mode mode = Mode.PIPES;
    private int ticks;
    private boolean done = true;

    public GameEpisode(AssetLoader assets) {
        this(new Bird(assets, new DashController()), new PipeManager(new PipeFactory(assets)),
                new CollisionDetector(), new ScoreManager(), new MonsterManager(assets),
                new BulletManager(assets), new PowerUpManager(assets), null);
    }

    GameEpisode(Bird bird, PipeManager pipes, CollisionDetector collisions, ScoreManager score,
                MonsterManager monsters, BulletManager bullets, PowerUpManager powerUps, SoundPlayer sound) {
        this.bird = bird;
        this.pipes = pipes;
        this.collisions = collisions;
        this.score = score;
        this.monsters = monsters;
        this.bullets = bullets;
        this.powerUps = powerUps;
        this.sound = sound;
        bird.setBulletManager(bullets);
        powerUps.setCollisionTarget(bird, () -> {
            bird.activateDash();
            if (sound != null) {
                sound.playSwoosh();
            }
        });
    }

    public void reset(long seed, Mode mode) {
        this.mode = mode;
        bird.reset();
        pipes.setSeed(seed);
        monsters.setSeed(seed ^ 0x9E3779B97F4A7C15L);
        powerUps.setSeed(seed ^ 0xD1B54A32D192ED03L);
        pipes.setPowerUpManager(mode == Mode.FULL ? powerUps : null);
        pipes.reset();
        monsters.reset();
        bullets.reset();
        powerUps.reset();
        score.reset();
        ticks = 0;
        done = false;
    }

    public void step(boolean flap) {
        if (done) {
            return;
        }
        ticks++;
        if (flap) {
            bird.flap();
            if (sound != null) {
                sound.playFlap();
            }
        }
        bird.update();
        pipes.setSpeedMultiplier(bird.getDashSpeedMultiplier());
        pipes.update();
        if (mode == Mode.FULL) {
            powerUps.update();
        }
        if (mode != Mode.PIPES) {
            monsters.update(pipes.getPipes(), bird.getX(), bird.width);
        }
        if (mode == Mode.FULL) {
            bullets.update();
            bullets.checkCollisionWith(monsters.getMonsters());
        }
        done = !bird.isInvincible()
                ? collisions.hasCollision(bird, pipes.getPipes())
                    || collisions.checkCollisionWithMonsters(bird, monsters.getMonsters())
                : bird.isOutOfBounds();
        if (done) {
            score.updateHighScore();
            if (sound != null) {
                sound.playHit();
            }
            return;
        }
        for (Pipe pipe : pipes.getPipes()) {
            if (pipe.isTopPipe() && !pipe.isScored() && pipe.getRightEdge() <= bird.getX()) {
                pipe.markScored();
                score.addPoint();
                if (sound != null) {
                    sound.playPoint();
                }
            }
        }
    }

    public Observation observe() {
        int birdRight = bird.getX() + bird.width;
        int birdCenterY = bird.getY() + bird.height / 2;
        int pipeDistance = GameConstants.PIPE_SPAWN_X - birdRight;
        int gapCenter = (GameConstants.PIPE_MIN_GAP_Y + GameConstants.PIPE_MAX_GAP_Y
                + GameConstants.PIPE_GAP) / 2;
        for (Pipe pipe : pipes.getPipes()) {
            if (pipe.isTopPipe() && pipe.getRightEdge() > bird.getX()) {
                pipeDistance = pipe.getLeftEdge() - birdRight;
                gapCenter = pipe.getGapEdgeY() + GameConstants.PIPE_GAP / 2;
                break;
            }
        }
        int enemyDistance = 800;
        int enemyDelta = 0;
        for (Monster monster : monsters.getMonsters()) {
            Rectangle bounds = monster.getBounds();
            int distance = bounds.x - birdRight;
            if (monster.isAlive() && bounds.x + bounds.width > bird.getX() && distance < enemyDistance) {
                enemyDistance = distance;
                enemyDelta = birdCenterY - (bounds.y + bounds.height / 2);
            }
        }
        PowerUpManager.Pickup pickup = powerUps.nextPickup(bird.getX());
        int pickupDistance = 800;
        int pickupDelta = 0;
        int pickupType = 0;
        if (pickup != null) {
            Rectangle bounds = pickup.bounds();
            pickupDistance = bounds.x - birdRight;
            pickupDelta = birdCenterY - (bounds.y + bounds.height / 2);
            pickupType = pickup.type();
        }
        return new Observation(bird.getY(), bird.getVelocityY(), pipeDistance, birdCenterY - gapCenter,
                score.getScore(), done, enemyDistance, enemyDelta, pickupDistance, pickupDelta, pickupType,
                bird.getBulletCount(), bird.getDashSpeedMultiplier(), bird.isDashing());
    }

    public record Observation(int y, double velocity, int pipeDistance, int gapDelta, int score,
                              boolean done, int enemyDistance, int enemyDelta, int pickupDistance,
                              int pickupDelta, int pickupType, int ammo, double pipeSpeed, boolean dash) {
        public void appendJson(StringBuilder json) {
            json.append('[').append(y).append(',').append(velocity).append(',').append(pipeDistance)
                    .append(',').append(gapDelta).append(',').append(score).append(',').append(done)
                    .append(',').append(enemyDistance).append(',').append(enemyDelta)
                    .append(',').append(pickupDistance).append(',').append(pickupDelta)
                    .append(',').append(pickupType).append(',').append(ammo).append(',')
                    .append(pipeSpeed).append(',').append(dash).append(']');
        }

        public double[] inputs() {
            return new double[] {
                    (y - 355) / 300.0, velocity / 10, pipeDistance / 400.0, gapDelta / 150.0,
                    Math.max(0, 1 - enemyDistance / 400.0), enemyDelta / 150.0,
                    Math.max(0, 1 - pickupDistance / 400.0), pickupDelta / 150.0,
                    pickupType, ammo / 6.0, pipeSpeed - 1, dash ? 1 : 0
            };
        }
    }

    public void render(Graphics2D graphics) {
        pipes.render(graphics);
        powerUps.render(graphics);
        monsters.render(graphics);
        bullets.render(graphics);
        bird.render(graphics);
    }

    public boolean isDone() { return done; }
    public int ticks() { return ticks; }
    public ScoreManager score() { return score; }
}
