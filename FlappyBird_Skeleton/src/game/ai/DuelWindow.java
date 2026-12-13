package game.ai;

import game.core.AssetLoader;
import game.core.GameEpisode;
import game.utils.GameConstants;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenuBar;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Locale;

public final class DuelWindow {
    public static final int DEFAULT_TICKS = 15000;
    private static final double NANOS_PER_TICK = 1_000_000_000.0 / GameConstants.FPS;

    private final JFrame frame = new JFrame("Flappy Bird - Play vs AI");
    private final JLabel playerScore = new JLabel("", SwingConstants.CENTER);
    private final JLabel opponentScore = new JLabel("", SwingConstants.CENTER);
    private final JLabel status = new JLabel();
    private final JButton start = new JButton("Start match");
    private final Timer timer = new Timer(8, event -> update());
    private final DuelMatch match;
    private final EpisodePanel playerView;
    private final EpisodePanel opponentView;
    private final long seed;

    private boolean spaceHeld;
    private boolean flapQueued;
    private long lastUpdate;
    private double elapsed;

    public DuelWindow(NeatPolicy policy, long seed, int maxTicks) {
        if (maxTicks < 1) {
            throw new IllegalArgumentException("The match needs a positive tick limit");
        }
        this.seed = seed;
        AssetLoader assets = new AssetLoader();
        match = new DuelMatch(assets, policy, maxTicks);
        playerView = new EpisodePanel(assets, match.player(), 324, false);
        opponentView = new EpisodePanel(assets, match.opponent(), 324, false);
        match.reset(seed);
        refreshLabels();

        JPanel lanes = new JPanel(new GridLayout(1, 2, 8, 0));
        lanes.add(lane(playerScore, playerView));
        lanes.add(lane(opponentScore, opponentView));
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 6));
        start.setFocusable(false);
        start.addActionListener(event -> begin());
        controls.add(start);
        controls.add(status);
        status.setText("Space to start or flap  |  Seed " + seed);
        JPanel content = new JPanel(new BorderLayout());
        content.setBorder(BorderFactory.createEmptyBorder(8, 8, 0, 8));
        content.add(lanes, BorderLayout.CENTER);
        content.add(controls, BorderLayout.SOUTH);
        bindSpace(content);

        frame.setContentPane(content);
        frame.setResizable(false);
        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent event) {
                timer.stop();
            }

            @Override
            public void windowDeactivated(WindowEvent event) {
                spaceHeld = false;
            }
        });
        frame.pack();
        frame.setLocationRelativeTo(null);
    }

    public void show() {
        frame.setVisible(true);
    }

    public void show(JMenuBar menu) {
        frame.setJMenuBar(menu);
        frame.pack();
        frame.setLocationRelativeTo(null);
        show();
    }

    public void close() {
        timer.stop();
        frame.dispose();
    }

    private static JPanel lane(JLabel score, EpisodePanel view) {
        score.setFont(score.getFont().deriveFont(Font.BOLD, 16f));
        score.setBorder(BorderFactory.createEmptyBorder(6, 0, 6, 0));
        JPanel lane = new JPanel(new BorderLayout());
        lane.add(score, BorderLayout.NORTH);
        lane.add(view, BorderLayout.CENTER);
        return lane;
    }

    private void bindSpace(JPanel content) {
        content.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("pressed SPACE"), "flap");
        content.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("released SPACE"), "release");
        content.getActionMap().put("flap", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                if (!spaceHeld) {
                    if (!timer.isRunning()) {
                        begin();
                    } else {
                        flapQueued = true;
                    }
                    spaceHeld = true;
                }
            }
        });
        content.getActionMap().put("release", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                spaceHeld = false;
            }
        });
    }

    private void begin() {
        match.reset(seed);
        playerView.refresh(true);
        opponentView.refresh(true);
        flapQueued = false;
        spaceHeld = false;
        elapsed = 0;
        lastUpdate = System.nanoTime();
        start.setText("Restart");
        status.setText("Space to flap  |  Seed " + seed);
        refreshLabels();
        timer.start();
    }

    private void update() {
        long now = System.nanoTime();
        elapsed += Math.min(now - lastUpdate, 6 * NANOS_PER_TICK);
        lastUpdate = now;
        while (elapsed >= NANOS_PER_TICK && !match.finished()) {
            boolean playerActive = !match.finished(match.player());
            boolean opponentActive = !match.finished(match.opponent());
            match.step(flapQueued);
            flapQueued = false;
            if (playerActive) {
                playerView.refresh(false);
            }
            if (opponentActive) {
                opponentView.refresh(false);
            }
            elapsed -= NANOS_PER_TICK;
        }
        refreshLabels();
        if (match.finished()) {
            timer.stop();
            start.setText("Rematch");
            status.setText(switch (match.result()) {
                case PLAYER -> "You win" + tiebreak();
                case AI -> "AI wins" + tiebreak();
                case DRAW -> "Draw";
            });
        }
    }

    private String tiebreak() {
        return match.player().score().getScore() == match.opponent().score().getScore()
                ? " on survival time" : "";
    }

    private void refreshLabels() {
        playerScore.setText(scoreLabel("You", match.player()));
        opponentScore.setText(scoreLabel("AI", match.opponent()));
    }

    private String scoreLabel(String name, GameEpisode episode) {
        String score = name + "   " + episode.score().getScore() + " pipes";
        if (match.finished(episode)) {
            double seconds = (double) episode.ticks() / GameConstants.FPS;
            score += String.format(Locale.ROOT, "   |   %.3f s", seconds);
        }
        return score;
    }
}
