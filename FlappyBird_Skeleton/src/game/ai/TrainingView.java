package game.ai;

import game.core.AssetLoader;
import game.entities.Floor;
import game.rendering.BackgroundRenderer;
import game.rendering.HudRenderer;
import game.utils.GameConstants;

import javax.swing.JFrame;
import javax.swing.JPanel;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;

final class TrainingView extends JPanel {
    private final PipeEpisode episode;
    private final BackgroundRenderer background;
    private final Floor floor;
    private final HudRenderer hud;
    private final JFrame frame;

    TrainingView(AssetLoader assets, PipeEpisode episode) {
        this.episode = episode;
        background = new BackgroundRenderer(assets);
        floor = new Floor(assets);
        hud = new HudRenderer(assets);
        setPreferredSize(new Dimension(GameConstants.SCREEN_WIDTH, GameConstants.SCREEN_HEIGHT));

        frame = new JFrame("Flappy Bird - NEAT");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setResizable(false);
        frame.setContentPane(this);
        frame.pack();
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }

    void refresh(boolean reset) {
        if (reset) {
            background.reset();
        } else {
            background.update();
            floor.update();
        }
        repaint();
    }

    void close() {
        frame.dispose();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D canvas = (Graphics2D) graphics.create();
        try {
            background.render(canvas);
            episode.render(canvas);
            floor.render(canvas);
            if (episode.isDone()) {
                hud.renderGameOverScreen(canvas, episode.score());
            } else {
                hud.renderMainScore(canvas, episode.score());
            }
        } finally {
            canvas.dispose();
        }
    }
}
