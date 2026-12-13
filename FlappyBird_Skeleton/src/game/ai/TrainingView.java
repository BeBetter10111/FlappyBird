package game.ai;

import game.core.AssetLoader;
import game.core.GameEpisode;
import game.utils.GameConstants;

import javax.swing.JFrame;

final class TrainingView {
    private final EpisodePanel panel;
    private final JFrame frame;

    TrainingView(AssetLoader assets, GameEpisode episode) {
        panel = new EpisodePanel(assets, episode, GameConstants.SCREEN_WIDTH, true);

        frame = new JFrame("Flappy Bird - NEAT");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setResizable(false);
        frame.setContentPane(panel);
        frame.pack();
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }

    void refresh(boolean reset) {
        panel.refresh(reset);
    }

    void close() {
        frame.dispose();
    }

}
