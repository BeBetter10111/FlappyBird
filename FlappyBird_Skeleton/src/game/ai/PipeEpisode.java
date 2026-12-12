package game.ai;

import game.core.AssetLoader;
import game.core.CollisionDetector;
import game.core.DashController;
import game.core.ScoreManager;
import game.entities.Bird;
import game.entities.Pipe;
import game.entities.PipeFactory;
import game.entities.PipeManager;
import game.utils.GameConstants;

import java.awt.Graphics2D;

final class PipeEpisode {
    private final Bird bird;
    private final PipeFactory pipeFactory;
    private final PipeManager pipes;
    private final CollisionDetector collisions = new CollisionDetector();
    private final ScoreManager score = new ScoreManager();
    private boolean done;

    PipeEpisode(AssetLoader assets) {
        bird = new Bird(assets, new DashController());
        pipeFactory = new PipeFactory(assets);
        pipes = new PipeManager(pipeFactory);
    }

    void reset(long seed) {
        bird.reset();
        pipeFactory.setSeed(seed);
        pipes.reset();
        score.reset();
        done = false;
    }

    void step(boolean flap) {
        if (done) {
            return;
        }
        if (flap) {
            bird.flap();
        }
        bird.update();
        pipes.update();
        done = collisions.hasCollision(bird, pipes.getPipes());
        if (done) {
            score.updateHighScore();
            return;
        }
        for (Pipe pipe : pipes.getPipes()) {
            if (pipe.isTopPipe() && !pipe.isScored() && pipe.getRightEdge() <= bird.getX()) {
                pipe.markScored();
                score.addPoint();
            }
        }
    }

    void appendObservation(StringBuilder json) {
        int distance = GameConstants.PIPE_SPAWN_X - bird.getX() - bird.width;
        int gapCenter = (GameConstants.PIPE_MIN_GAP_Y + GameConstants.PIPE_MAX_GAP_Y
                + GameConstants.PIPE_GAP) / 2;
        for (Pipe pipe : pipes.getPipes()) {
            if (pipe.isTopPipe() && !pipe.isScored() && pipe.getRightEdge() > bird.getX()) {
                distance = pipe.getLeftEdge() - bird.getX() - bird.width;
                gapCenter = pipe.getGapEdgeY() + GameConstants.PIPE_GAP / 2;
                break;
            }
        }
        int gapDelta = bird.getY() + bird.height / 2 - gapCenter;
        json.append('[').append(bird.getY()).append(',').append(bird.getVelocityY())
                .append(',').append(distance).append(',').append(gapDelta)
                .append(',').append(score.getScore()).append(',').append(done).append(']');
    }

    void render(Graphics2D graphics) {
        pipes.render(graphics);
        bird.render(graphics);
    }

    boolean isDone() { return done; }
    ScoreManager score() { return score; }
}
