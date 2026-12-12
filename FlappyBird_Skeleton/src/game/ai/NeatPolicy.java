package game.ai;

import game.core.GameEpisode.Observation;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class NeatPolicy {
    private static final String VERSION = "flappy-neat-v1";

    private record Link(int source, double weight) {}
    private record Node(int index, double bias, double response, List<Link> inputs) {}

    private final int inputCount;
    private final List<Node> nodes;
    private final double[] values;

    private NeatPolicy(int inputCount, List<Node> nodes, int valueCount) {
        this.inputCount = inputCount;
        this.nodes = nodes;
        values = new double[valueCount];
    }

    public static NeatPolicy read(Path path) throws IOException {
        return parse(Files.readString(path));
    }

    static NeatPolicy parse(String text) {
        List<String> lines = text.strip().lines().toList();
        if (lines.isEmpty()) {
            throw new IllegalArgumentException("Missing NEAT policy");
        }
        String[] header = lines.getFirst().split("\\s+");
        if (header.length != 2 || !VERSION.equals(header[0])) {
            throw new IllegalArgumentException("Expected a flappy-neat-v1 policy");
        }
        try {
            int inputs = Integer.parseInt(header[1]);
            if (inputs != 4 && inputs != 12) {
                throw new IllegalArgumentException("Expected 4 or 12 network inputs");
            }
            return parseNodes(lines, inputs);
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException("Invalid number in NEAT policy", error);
        }
    }

    private static NeatPolicy parseNodes(List<String> lines, int inputs) {
        Map<Integer, Integer> indexByKey = new HashMap<>();
        for (int index = 0; index < inputs; index++) {
            indexByKey.put(-index - 1, index);
        }
        List<Node> nodes = new ArrayList<>();
        int nextIndex = inputs + 1;
        for (String line : lines.subList(1, lines.size())) {
            String[] fields = line.strip().split("\\s+");
            if (fields.length < 3 || (fields.length - 3) % 2 != 0) {
                throw new IllegalArgumentException("Invalid NEAT policy node");
            }
            int key = Integer.parseInt(fields[0]);
            if (key < 0 || indexByKey.containsKey(key)) {
                throw new IllegalArgumentException("Duplicate or invalid NEAT node");
            }
            List<Link> links = new ArrayList<>();
            for (int field = 3; field < fields.length; field += 2) {
                Integer source = indexByKey.get(Integer.parseInt(fields[field]));
                if (source == null) {
                    throw new IllegalArgumentException("NEAT policy links must be in evaluation order");
                }
                links.add(new Link(source, finite(fields[field + 1])));
            }
            int index = key == 0 ? inputs : nextIndex++;
            nodes.add(new Node(index, finite(fields[1]), finite(fields[2]), links));
            indexByKey.put(key, index);
        }
        return new NeatPolicy(inputs, nodes, nextIndex);
    }

    private static double finite(String field) {
        double value = Double.parseDouble(field);
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("NEAT coefficients must be finite");
        }
        return value;
    }

    public boolean flap(Observation observation) {
        double[] inputs = observation.inputs();
        System.arraycopy(inputs, 0, values, 0, inputCount);
        for (Node node : nodes) {
            double sum = 0;
            for (Link link : node.inputs()) {
                sum += values[link.source()] * link.weight();
            }
            double activation = 2.5 * (node.bias() + node.response() * sum);
            values[node.index()] = Math.tanh(Math.clamp(activation, -60.0, 60.0));
        }
        return values[inputCount] > 0;
    }
}
