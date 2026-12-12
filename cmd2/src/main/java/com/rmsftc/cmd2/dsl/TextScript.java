package com.rmsftc.cmd2.dsl;

import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.cmd2.frp.group.ParallelStreamGroup;
import com.rmsftc.cmd2.frp.group.SequentialStreamGroup;

import java.util.ArrayList;
import java.util.List;

/**
 * Parses a text auto into a stream. One step per line; {@code #} starts a
 * comment. Built-in lines:
 *
 * <pre>
 * collect partner        # a registered verb with arguments
 * wait 500               # milliseconds
 * parallel {             # block runs together
 *   spinup 2800
 *   drive garden
 * }
 * repeat 3 {             # block repeats
 *   collect flower
 *   shoot
 * }
 * </pre>
 */
public final class TextScript {
    private TextScript() {
    }

    public static Stream<Boolean> parse(VerbRegistry verbs, String text) {
        List<String> lines = new ArrayList<>();
        for (String raw : text.split("\\R")) {
            String line = raw.split("#")[0].trim();
            if (!line.isEmpty()) {
                lines.add(line);
            }
        }
        int[] index = {0};
        List<Command> steps = parseBlock(verbs, lines, index);
        return new SequentialStreamGroup(steps.toArray(new Command[0]));
    }

    private static List<Command> parseBlock(VerbRegistry verbs, List<String> lines,
                                            int[] index) {
        List<Command> steps = new ArrayList<>();
        while (index[0] < lines.size()) {
            String line = lines.get(index[0]++);
            if (line.equals("}")) {
                break;
            } else if (line.startsWith("parallel")) {
                List<Command> inner = parseBlock(verbs, lines, index);
                steps.add(new ParallelStreamGroup(inner.toArray(new Command[0])));
            } else if (line.startsWith("repeat")) {
                int times = Integer.parseInt(line.split("\\s+")[1]);
                int start = index[0];
                List<Command> inner = parseBlock(verbs, lines, index);
                for (int i = 0; i < times; i++) {
                    int[] replay = {start};
                    steps.addAll(parseBlock(verbs, lines, replay));
                }
            } else if (line.startsWith("wait")) {
                steps.add(Streams.waitMs(Long.parseLong(line.split("\\s+")[1])));
            } else {
                String[] parts = line.split("\\s+");
                String[] args = new String[parts.length - 1];
                System.arraycopy(parts, 1, args, 0, args.length);
                steps.add(verbs.create(parts[0], args));
            }
        }
        return steps;
    }
}
