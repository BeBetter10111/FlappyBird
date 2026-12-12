package game.core;

import game.entities.Floor;
import game.rendering.BackgroundRenderer;
import game.rendering.HudRenderer;
import game.utils.GameConstants;

import java.awt.Canvas;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.image.BufferStrategy;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;

public class GameLoop extends Canvas implements Runnable {
    private final GameEpisode episode;
    private final Floor floor;
    private final BackgroundRenderer background;
    private final HudRenderer hud;
    private final AtomicBoolean spacePressed = new AtomicBoolean();
    private Thread gameThread;
    private volatile boolean running;

    GameLoop(GameEpisode episode, Floor floor, BackgroundRenderer background, HudRenderer hud) {
        this.episode = episode;
        this.floor = floor;
        this.background = background;
        this.hud = hud;
        setPreferredSize(new Dimension(GameConstants.SCREEN_WIDTH, GameConstants.SCREEN_HEIGHT));
        setFocusable(true);
        addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent event) {
                if (event.getKeyCode() == KeyEvent.VK_SPACE) {
                    spacePressed.set(true);
                }
            }
        });
    }

    public void start() {
        running = true;
        gameThread = new Thread(this);
        gameThread.start();
    }

    public void stop() {
        running = false;
        try {
            gameThread.join();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void run() {
        long lastTime = System.nanoTime();
        double nanosPerTick = 1_000_000_000.0 / GameConstants.FPS;
        double delta = 0;
        while (running) {
            long now = System.nanoTime();
            delta += (now - lastTime) / nanosPerTick;
            lastTime = now;
            while (delta >= 1) {
                update();
                delta--;
            }
            render();
        }
    }

    private void update() {
        floor.update();
        background.update();
        boolean flap = spacePressed.getAndSet(false);
        if (episode.isDone() && flap) {
            episode.reset(ThreadLocalRandom.current().nextLong(), GameEpisode.Mode.FULL);
            background.reset();
        } else {
            episode.step(flap);
        }
    }

    private void render() {
        BufferStrategy buffers = getBufferStrategy();
        if (buffers == null) {
            createBufferStrategy(3);
            return;
        }
        Graphics2D graphics = (Graphics2D) buffers.getDrawGraphics();
        try {
            background.render(graphics);
            episode.render(graphics);
            floor.render(graphics);
            if (episode.isDone()) {
                hud.renderGameOverScreen(graphics, episode.score());
            } else {
                hud.renderMainScore(graphics, episode.score());
            }
        } finally {
            graphics.dispose();
        }
        buffers.show();
    }
}
