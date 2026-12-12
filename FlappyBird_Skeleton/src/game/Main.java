package game;

import game.ai.DuelWindow;
import game.ai.NeatPolicy;
import game.core.GameLoop;
import game.core.GameLoopBuilder;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ThreadLocalRandom;

public class Main {
    public static void main(String[] args) throws IOException {
        if (args.length != 0) {
            if (args.length != 4 || !args[0].equals("--duel")) {
                throw new IllegalArgumentException("Usage: game.Main [--duel policy seed maxTicks]");
            }
            NeatPolicy policy = NeatPolicy.read(Path.of(args[1]));
            long seed = Long.parseLong(args[2]);
            int ticks = Integer.parseInt(args[3]);
            if (ticks < 1) {
                throw new IllegalArgumentException("The match needs a positive tick limit");
            }
            SwingUtilities.invokeLater(() -> new DuelWindow(policy, seed, ticks).show());
            return;
        }
        SwingUtilities.invokeLater(() -> {
            JFrame frame = new JFrame("Flappy Bird");

            // Builder pattern — tạo GameLoop với toàn bộ dependencies
            GameLoop gameLoop = new GameLoopBuilder().build();

            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.setResizable(false);
            frame.setJMenuBar(gameMenu(frame));
            frame.add(gameLoop);
            frame.pack();
            frame.setLocationRelativeTo(null);  
            frame.setVisible(true);

            gameLoop.requestFocusInWindow();
            gameLoop.start();
        });
    }

    private static JMenuBar gameMenu(JFrame frame) {
        JMenuItem versus = new JMenuItem("Play vs AI");
        versus.addActionListener(event -> openDuel(frame));
        JMenu game = new JMenu("Game");
        game.add(versus);
        JMenuBar menu = new JMenuBar();
        menu.add(game);
        return menu;
    }

    private static void openDuel(JFrame parent) {
        Path path = Path.of("out", "neat", "full", "winner.policy");
        if (!Files.isRegularFile(path)) {
            path = Path.of("ai", "models", "full.policy");
        }
        if (!Files.isRegularFile(path)) {
            JFileChooser chooser = new JFileChooser();
            chooser.setDialogTitle("Open a trained NEAT policy");
            chooser.setFileFilter(new FileNameExtensionFilter("NEAT policy (*.policy)", "policy"));
            if (chooser.showOpenDialog(parent) != JFileChooser.APPROVE_OPTION) {
                return;
            }
            path = chooser.getSelectedFile().toPath();
        }
        try {
            NeatPolicy policy = NeatPolicy.read(path);
            new DuelWindow(policy, ThreadLocalRandom.current().nextLong(), DuelWindow.DEFAULT_TICKS).show();
        } catch (IOException | IllegalArgumentException error) {
            JOptionPane.showMessageDialog(parent, error.getMessage(), "Could not open NEAT policy", JOptionPane.ERROR_MESSAGE);
        }
    }
}
