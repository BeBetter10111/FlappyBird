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
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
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
            SwingUtilities.invokeLater(() -> showDuel(policy, seed, ticks));
            return;
        }
        SwingUtilities.invokeLater(Main::openDefaultGame);
    }

    private static void openDefaultGame() {
        try {
            openDuel(defaultPolicy());
        } catch (IOException | IllegalArgumentException error) {
            JFrame solo = openSolo();
            JOptionPane.showMessageDialog(solo, "Choose a NEAT policy from Game > Play vs AI.",
                    "AI policy unavailable", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    private static JFrame openSolo() {
        JFrame frame = new JFrame("Flappy Bird - Solo");
        GameLoop gameLoop = new GameLoopBuilder().build();
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                closeSolo(frame, gameLoop);
            }
        });
        frame.setResizable(false);
        frame.setJMenuBar(gameMenu("Play vs AI", () -> openDuelFromSolo(frame, gameLoop)));
        frame.add(gameLoop);
        frame.pack();
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);

        gameLoop.requestFocusInWindow();
        gameLoop.start();
        return frame;
    }

    private static void closeSolo(JFrame frame, GameLoop gameLoop) {
        if (!frame.isEnabled()) {
            return;
        }
        frame.setEnabled(false);
        new Thread(() -> {
            gameLoop.stop();
            SwingUtilities.invokeLater(frame::dispose);
        }, "close-solo").start();
    }

    private static JMenuBar gameMenu(String label, Runnable switchMode) {
        JMenuItem mode = new JMenuItem(label);
        mode.addActionListener(event -> switchMode.run());
        JMenu game = new JMenu("Game");
        game.add(mode);
        JMenuBar menu = new JMenuBar();
        menu.add(game);
        return menu;
    }

    private static NeatPolicy defaultPolicy() throws IOException {
        try {
            return NeatPolicy.read(Path.of("out", "neat", "full", "winner.policy"));
        } catch (IOException | IllegalArgumentException error) {
            return NeatPolicy.read(Path.of("ai", "models", "full.policy"));
        }
    }

    private static void openDuel(NeatPolicy policy) {
        showDuel(policy, ThreadLocalRandom.current().nextLong(), DuelWindow.DEFAULT_TICKS);
    }

    private static void showDuel(NeatPolicy policy, long seed, int ticks) {
        DuelWindow duel = new DuelWindow(policy, seed, ticks);
        duel.show(gameMenu("Play Solo", () -> {
            duel.close();
            openSolo();
        }));
    }

    private static void openDuelFromSolo(JFrame parent, GameLoop gameLoop) {
        try {
            NeatPolicy policy;
            try {
                policy = defaultPolicy();
            } catch (IOException | IllegalArgumentException error) {
                JFileChooser chooser = new JFileChooser();
                chooser.setDialogTitle("Open a trained NEAT policy");
                chooser.setFileFilter(new FileNameExtensionFilter("NEAT policy (*.policy)", "policy"));
                if (chooser.showOpenDialog(parent) != JFileChooser.APPROVE_OPTION) {
                    return;
                }
                policy = NeatPolicy.read(chooser.getSelectedFile().toPath());
            }
            openDuel(policy);
            closeSolo(parent, gameLoop);
        } catch (IOException | IllegalArgumentException error) {
            JOptionPane.showMessageDialog(parent, error.getMessage(), "Could not open NEAT policy", JOptionPane.ERROR_MESSAGE);
        }
    }
}
