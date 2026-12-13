package com.rmsftc.cmd2.dsl;

import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.cmd2.frp.group.ParallelStreamGroup;
import com.rmsftc.cmd2.frp.group.SequentialStreamGroup;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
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
 *
 * Every character/keyword is configurable via {@link ScriptSyntax}.
 * Scripts can come from a string, a file, {@link #check}ed without
 * running, or edited in the generated HTML editor
 * ({@link ScriptEditor}).
 */
public final class TextScript {
    private TextScript() {
    }

    public static Stream<Boolean> parse(VerbRegistry verbs, String text) {
        return parse(verbs, ScriptSyntax.defaults(), text);
    }

    public static Stream<Boolean> parse(VerbRegistry verbs, ScriptSyntax syntax, String text) {
        List<String> lines = cleanLines(syntax, text);
        int[] index = {0};
        List<Command> steps = parseBlock(verbs, syntax, lines, index);
        return new SequentialStreamGroup(steps.toArray(new Command[0]));
    }

    /** Parses a script file (UTF-8), e.g. from the Robot Controller storage. */
    public static Stream<Boolean> parseFile(VerbRegistry verbs, File file) throws IOException {
        return parseFile(verbs, ScriptSyntax.defaults(), file);
    }

    public static Stream<Boolean> parseFile(VerbRegistry verbs, ScriptSyntax syntax, File file)
            throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            return parse(verbs, syntax, readUtf8(in));
        }
    }

    /**
     * Checks a script without building it: unknown verbs, bad numbers,
     * unbalanced blocks. Returns one problem per line found; empty means
     * the script parses. Use it in tests, in an IDE checker, or before
     * running a pit-edited file.
     */
    public static List<String> check(VerbRegistry verbs, String text) {
        return check(verbs, ScriptSyntax.defaults(), text);
    }

    public static List<String> check(VerbRegistry verbs, ScriptSyntax syntax, String text) {
        List<String> problems = new ArrayList<>();
        String[] rawLines = text.split("\\R");
        int depth = 0;
        for (int i = 0; i < rawLines.length; i++) {
            String line = stripComment(syntax, rawLines[i]).trim();
            if (line.isEmpty()) continue;
            int lineNo = i + 1;
            if (line.equals(syntax.blockClose)) {
                depth--;
                if (depth < 0) {
                    problems.add("line " + lineNo + ": '" + syntax.blockClose + "' with no open block");
                    depth = 0;
                }
                continue;
            }
            String[] parts = line.split(syntax.argSeparator);
            String head = parts[0].trim();
            if (head.endsWith(syntax.blockOpen)) {
                head = head.substring(0, head.length() - syntax.blockOpen.length()).trim();
            }
            if (head.equals(syntax.parallelKeyword)) {
                depth++;
            } else if (head.equals(syntax.repeatKeyword)) {
                depth++;
                if (parts.length < 2 || !isInteger(parts[1])) {
                    problems.add("line " + lineNo + ": " + syntax.repeatKeyword
                            + " needs a count, e.g. '" + syntax.repeatKeyword + " 3 " + syntax.blockOpen + "'");
                }
            } else if (head.equals(syntax.waitKeyword)) {
                if (parts.length < 2 || !isInteger(parts[1])) {
                    problems.add("line " + lineNo + ": " + syntax.waitKeyword
                            + " needs milliseconds, e.g. '" + syntax.waitKeyword + " 500'");
                }
            } else if (!verbs.has(head)) {
                problems.add("line " + lineNo + ": unknown verb '" + head
                        + "' (registered: " + verbs.verbs() + ")");
            }
        }
        if (depth > 0) {
            problems.add("unclosed block: " + depth + " '" + syntax.blockOpen
                    + "' without '" + syntax.blockClose + "'");
        }
        return problems;
    }

    // java.nio.file.Files needs API 26; FTC minSdk is 24.
    private static String readUtf8(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return out.toString("UTF-8");
    }

    private static boolean isInteger(String value) {
        try {
            Long.parseLong(value.trim());
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static String stripComment(ScriptSyntax syntax, String line) {
        int at = line.indexOf(syntax.comment);
        return at >= 0 ? line.substring(0, at) : line;
    }

    private static List<String> cleanLines(ScriptSyntax syntax, String text) {
        List<String> lines = new ArrayList<>();
        for (String raw : text.split("\\R")) {
            String line = stripComment(syntax, raw).trim();
            if (!line.isEmpty()) {
                lines.add(line);
            }
        }
        return lines;
    }

    private static List<Command> parseBlock(VerbRegistry verbs, ScriptSyntax syntax,
                                            List<String> lines, int[] index) {
        List<Command> steps = new ArrayList<>();
        while (index[0] < lines.size()) {
            String line = lines.get(index[0]++);
            if (line.equals(syntax.blockClose)) {
                break;
            }
            String[] parts = line.split(syntax.argSeparator);
            String head = parts[0].trim();
            if (head.endsWith(syntax.blockOpen)) {
                head = head.substring(0, head.length() - syntax.blockOpen.length()).trim();
            }
            if (head.equals(syntax.parallelKeyword)) {
                List<Command> inner = parseBlock(verbs, syntax, lines, index);
                steps.add(new ParallelStreamGroup(inner.toArray(new Command[0])));
            } else if (head.equals(syntax.repeatKeyword)) {
                int times = Integer.parseInt(parts[1]);
                int start = index[0];
                parseBlock(verbs, syntax, lines, index);
                for (int i = 0; i < times; i++) {
                    int[] replay = {start};
                    steps.addAll(parseBlock(verbs, syntax, lines, replay));
                }
            } else if (head.equals(syntax.waitKeyword)) {
                steps.add(Streams.waitMs(Long.parseLong(parts[1])));
            } else {
                String[] args = new String[parts.length - 1];
                System.arraycopy(parts, 1, args, 0, args.length);
                steps.add(verbs.create(head, args));
            }
        }
        return steps;
    }
}
