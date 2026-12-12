package game.ai;

import game.core.AssetLoader;
import game.core.GameEpisode;

import javax.swing.SwingUtilities;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TrainingBridge {
    private static final String MODE = "\"mode\"\\s*:\\s*\"(pipes|enemies|full)\"";
    private static final Pattern RESET = Pattern.compile("\\{\\s*\"reset\"\\s*:\\s*(-?\\d+)\\s*,\\s*\"count\"\\s*:\\s*(\\d+)\\s*(?:,\\s*" + MODE + "\\s*)?}");
    private static final Pattern STEP = Pattern.compile("\\{\\s*\"step\"\\s*:\\s*\"([01]+)\"\\s*}");
    private static final Pattern EVALUATE = Pattern.compile("\\{\\s*\"evaluate\"\\s*:\\s*\"([A-Za-z0-9+/=]+)\"\\s*,\\s*\"seed\"\\s*:\\s*(-?\\d+)\\s*,\\s*\"ticks\"\\s*:\\s*(\\d+)\\s*,\\s*" + MODE + "\\s*}");
    private static final int MAX_BATCH_SIZE = 256;

    private final AssetLoader assets = new AssetLoader();
    private final List<GameEpisode> episodes = new ArrayList<>();
    private GameEpisode evaluationEpisode;
    private final boolean watch;
    private int batchSize;
    private TrainingView view;

    private TrainingBridge(boolean watch) {
        this.watch = watch;
    }

    public static void main(String[] args) throws Exception {
        boolean watch = args.length == 1 && args[0].equals("--watch");
        if (args.length > 0 && !watch) {
            throw new IllegalArgumentException("Usage: game.ai.TrainingBridge [--watch]");
        }
        TrainingBridge bridge = new TrainingBridge(watch);
        try (BufferedReader input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            for (String line; (line = input.readLine()) != null; ) {
                try {
                    System.out.println(bridge.handle(line.strip()));
                } catch (IllegalArgumentException error) {
                    System.out.println("{\"error\":\"" + error.getMessage() + "\"}");
                }
            }
        } finally {
            if (bridge.view != null) {
                SwingUtilities.invokeAndWait(bridge.view::close);
            }
        }
    }

    private String handle(String line) throws InterruptedException, InvocationTargetException {
        Matcher reset = RESET.matcher(line);
        Matcher step = STEP.matcher(line);
        Matcher evaluate = EVALUATE.matcher(line);
        StringBuilder reply = new StringBuilder("[");
        if (reset.matches()) {
            long seed = parseNumber(reset.group(1));
            long count = parseNumber(reset.group(2));
            if (count < 1 || count > MAX_BATCH_SIZE || (watch && count != 1)) {
                throw new IllegalArgumentException("Invalid batch size");
            }
            GameEpisode.Mode mode = parseMode(reset.group(3));
            update(() -> reset(seed, (int) count, mode, reply));
        } else if (step.matches()) {
            String actions = step.group(1);
            if (batchSize == 0 || actions.length() != batchSize) {
                throw new IllegalArgumentException("Reset first and send one action per episode");
            }
            update(() -> step(actions, reply));
        } else if (!watch && evaluate.matches()) {
            evaluate(evaluate, reply);
        } else {
            throw new IllegalArgumentException("Expected reset, step or headless evaluate");
        }
        return reply.append(']').toString();
    }

    private static GameEpisode.Mode parseMode(String mode) {
        return mode == null ? GameEpisode.Mode.PIPES : GameEpisode.Mode.valueOf(mode.toUpperCase(Locale.ROOT));
    }

    private void evaluate(Matcher command, StringBuilder reply) {
        long seed = parseNumber(command.group(2));
        long ticks = parseNumber(command.group(3));
        GameEpisode.Mode mode = parseMode(command.group(4));
        if (ticks < 1 || ticks > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Invalid episode length");
        }
        String models;
        try {
            models = new String(Base64.getDecoder().decode(command.group(1)), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("Invalid encoded NEAT policies");
        }
        String[] policies = models.split("\\n\\n");
        if (policies.length > MAX_BATCH_SIZE) {
            throw new IllegalArgumentException("Invalid evaluation batch size");
        }
        if (evaluationEpisode == null) {
            evaluationEpisode = new GameEpisode(assets);
        }
        for (int index = 0; index < policies.length; index++) {
            NeatPolicy policy = NeatPolicy.parse(policies[index]);
            evaluationEpisode.reset(seed, mode);
            while (!evaluationEpisode.isDone() && evaluationEpisode.ticks() < ticks) {
                evaluationEpisode.step(policy.flap(evaluationEpisode.observe()));
            }
            if (index > 0) {
                reply.append(',');
            }
            reply.append('[').append(evaluationEpisode.score().getScore()).append(',')
                    .append(evaluationEpisode.ticks()).append(',')
                    .append(evaluationEpisode.isDone()).append(']');
        }
    }

    private static long parseNumber(String number) {
        try {
            return Long.parseLong(number);
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException("Number is outside the signed 64-bit range");
        }
    }

    private void update(Runnable action) throws InterruptedException, InvocationTargetException {
        if (watch) {
            SwingUtilities.invokeAndWait(action);
        } else {
            action.run();
        }
    }

    private void reset(long seed, int count, GameEpisode.Mode mode, StringBuilder reply) {
        batchSize = count;
        while (episodes.size() < count) {
            episodes.add(new GameEpisode(assets));
        }
        for (int index = 0; index < count; index++) {
            GameEpisode episode = episodes.get(index);
            episode.reset(seed, mode);
            if (index > 0) {
                reply.append(',');
            }
            episode.observe().appendJson(reply);
        }
        if (watch) {
            if (view == null) {
                view = new TrainingView(assets, episodes.getFirst());
            }
            view.refresh(true);
        }
    }

    private void step(String actions, StringBuilder reply) {
        for (int index = 0; index < batchSize; index++) {
            if (index > 0) {
                reply.append(',');
            }
            GameEpisode episode = episodes.get(index);
            if (episode.isDone()) {
                reply.append("null");
                continue;
            }
            episode.step(actions.charAt(index) == '1');
            episode.observe().appendJson(reply);
        }
        if (view != null) {
            view.refresh(false);
        }
    }
}
