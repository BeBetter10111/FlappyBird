package game.ai;

import game.core.AssetLoader;
import game.core.GameEpisode;
import game.entities.Floor;
import game.rendering.BackgroundRenderer;
import game.rendering.HudRenderer;
import game.utils.GameConstants;

import javax.swing.JPanel;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;

final class EpisodePanel extends JPanel {
    private final GameEpisode episode;
    private final BackgroundRenderer background;
    private final Floor floor;
    private final HudRenderer hud;

    EpisodePanel(AssetLoader assets, GameEpisode episode, int width, boolean showHud) {
        this.episode = episode;
        background = new BackgroundRenderer(assets);
        floor = new Floor(assets);
        hud = showHud ? new HudRenderer(assets) : null;
        setPreferredSize(new Dimension(width, width * GameConstants.SCREEN_HEIGHT / GameConstants.SCREEN_WIDTH));
    }

    void refresh(boolean reset) {
        if (reset) {
            background.reset();
            floor.reset();
        } else {
            background.update();
            floor.update();
        }
        repaint();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D canvas = (Graphics2D) graphics.create();
        try {
            canvas.scale((double) getWidth() / GameConstants.SCREEN_WIDTH,
                    (double) getHeight() / GameConstants.SCREEN_HEIGHT);
            background.render(canvas);
            episode.render(canvas);
            floor.render(canvas);
            if (hud != null) {
                if (episode.isDone()) {
                    hud.renderGameOverScreen(canvas, episode.score());
                } else {
                    hud.renderMainScore(canvas, episode.score());
                }
            }
        } finally {
            canvas.dispose();
        }
    }
}
