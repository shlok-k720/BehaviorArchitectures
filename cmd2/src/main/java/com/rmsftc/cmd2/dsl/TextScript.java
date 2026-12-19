package com.rmsftc.cmd2.dsl;

import com.rmsftc.utils.logger.Logger;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.cmd2.frp.group.ParallelStreamGroup;
import com.rmsftc.cmd2.frp.group.SequentialStreamGroup;
import com.rmsftc.cmd2.logging.LogType;
import com.rmsftc.cmd2.validation.Validate;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Parses a text auto into a stream. One step per line; {@code #} starts a
 * line comment and triple-quotes start/end a multiline comment (like
 * Python). Built-in lines:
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
 * ({@link ScriptEditor}). {@link #parse} validates with the same rules
 * as {@link #check} first and throws {@link IllegalArgumentException}
 * with the offending line number; verb factories are only invoked for a
 * valid script, exactly once per step the script builds (a
 * {@code repeat 3} block invokes its verbs three times, not four).
 *
 * <p>Typed verbs ({@link VerbRegistry#registerInt} and friends) are
 * checked by argument type too: {@code spinup fast} is a line-numbered
 * check error, found before the script ever runs.
 */
public final class TextScript {
    private TextScript() {
    }

    public static Stream<Boolean> parse(VerbRegistry verbs, String text) {
        return parse(verbs, ScriptSyntax.defaults(), text);
    }

    public static Stream<Boolean> parse(VerbRegistry verbs, ScriptSyntax syntax, String text) {
        Validate.notNull(verbs, "TextScript.parse verbs");
        Validate.notNull(syntax, "TextScript.parse syntax");
        Validate.notNull(text, "TextScript.parse text");
        List<String> problems = check(verbs, syntax, text);
        if (!problems.isEmpty()) {
            StringBuilder message = new StringBuilder();
            for (String problem : problems) {
                if (message.length() > 0) message.append('\n');
                message.append(problem);
            }
            Logger.error(LogType.DSL, "dsl", "script rejected: "
                    + problems.size() + " problem(s):\n" + message);
            throw new IllegalArgumentException(message.toString());
        }
        List<Line> lines = cleanLines(syntax, text);
        int[] index = {0};
        List<Command> steps = parseBlock(verbs, syntax, lines, index, 0);
        Logger.info(LogType.DSL, "dsl", "script parsed: "
                + steps.size() + " top-level step(s)");
        return new SequentialStreamGroup(steps);
    }

    /** Parses a script file (UTF-8), e.g. from the Robot Controller storage. */
    public static Stream<Boolean> parseFile(VerbRegistry verbs, File file) throws IOException {
        return parseFile(verbs, ScriptSyntax.defaults(), file);
    }

    public static Stream<Boolean> parseFile(VerbRegistry verbs, ScriptSyntax syntax, File file)
            throws IOException {
        Validate.notNull(verbs, "TextScript.parseFile verbs");
        Validate.notNull(syntax, "TextScript.parseFile syntax");
        Validate.notNull(file, "TextScript.parseFile file");
        Logger.info(LogType.DSL, "dsl", "parsing script file " + file.getPath());
        try (InputStream in = new FileInputStream(file)) {
            return parse(verbs, syntax, readUtf8(in));
        } catch (IOException e) {
            Logger.error(LogType.DSL, "dsl", "could not read script file "
                    + file.getPath() + ": " + e);
            throw e;
        }
    }

    /**
     * Checks a script without building it: unknown verbs, typed-verb
     * argument mistakes ({@code spinup fast} for an integer verb),
     * missing or negative counts/durations, missing block-open,
     * trailing tokens, unbalanced blocks. Returns one problem per line
     * found, each with its line number; empty means the script parses.
     * Use it in tests, in an IDE checker, or before running a
     * pit-edited file.
     */
    public static List<String> check(VerbRegistry verbs, String text) {
        return check(verbs, ScriptSyntax.defaults(), text);
    }

    public static List<String> check(VerbRegistry verbs, ScriptSyntax syntax, String text) {
        Validate.notNull(verbs, "TextScript.check verbs");
        Validate.notNull(syntax, "TextScript.check syntax");
        Validate.notNull(text, "TextScript.check text");
        List<String> problems = new ArrayList<>();
        List<Integer> openBlocks = new ArrayList<>();
        for (Line line : cleanLines(syntax, text)) {
            if (line.text.startsWith("\u0000")) {
                problems.add("line " + line.number + ": unclosed multiline comment, missing '"
                        + syntax.blockComment + "'");
                continue;
            }
            LineInfo info = analyze(verbs, syntax, line);
            if (info.problem != null) {
                problems.add(info.problem);
            }
            if (info.kind == Kind.PARALLEL || info.kind == Kind.REPEAT) {
                openBlocks.add(line.number);
            } else if (info.kind == Kind.CLOSE) {
                if (openBlocks.isEmpty()) {
                    problems.add("line " + line.number + ": '" + syntax.blockClose
                            + "' with no open block");
                } else {
                    openBlocks.remove(openBlocks.size() - 1);
                }
            }
        }
        for (int openLine : openBlocks) {
            problems.add("line " + openLine + ": unclosed block, missing '"
                    + syntax.blockClose + "'");
        }
        return problems;
    }

    private enum Kind {
        CLOSE, PARALLEL, REPEAT, WAIT, VERB
    }

    private static final class Line {
        final String text;
        final int number;

        Line(String text, int number) {
            this.text = text;
            this.number = number;
        }
    }

    private static final class LineInfo {
        final Kind kind;
        final String head;
        final String[] args;
        final String problem;

        LineInfo(Kind kind, String head, String[] args, String problem) {
            this.kind = kind;
            this.head = head;
            this.args = args;
            this.problem = problem;
        }
    }

    /**
     * Classifies one line and validates it. Shared by check and parse so
     * the two can never disagree about what is valid.
     */
    private static LineInfo analyze(VerbRegistry verbs, ScriptSyntax syntax, Line line) {
        String[] tokens = tokens(syntax, line.text);
        String head = tokens[0];
        if (head.equals(syntax.blockClose)) {
            String problem = tokens.length > 1
                    ? "line " + line.number + ": trailing tokens after '"
                            + syntax.blockClose + "'"
                    : null;
            return new LineInfo(Kind.CLOSE, head, new String[0], problem);
        }

        // Normalize a trailing block-open: "parallel {", "parallel{",
        // and "repeat 3{" all count as opening a block.
        boolean blockOpen = false;
        List<String> args = new ArrayList<>();
        for (int i = 1; i < tokens.length; i++) {
            args.add(tokens[i]);
        }
        if (head.length() > syntax.blockOpen.length()
                && head.endsWith(syntax.blockOpen)) {
            head = head.substring(0, head.length() - syntax.blockOpen.length());
            blockOpen = true;
        }
        if (!args.isEmpty()) {
            String last = args.get(args.size() - 1);
            if (last.equals(syntax.blockOpen)) {
                args.remove(args.size() - 1);
                blockOpen = true;
            } else if (last.length() > syntax.blockOpen.length()
                    && last.endsWith(syntax.blockOpen)) {
                args.set(args.size() - 1,
                        last.substring(0, last.length() - syntax.blockOpen.length()));
                blockOpen = true;
            }
        }
        String[] argArray = args.toArray(new String[0]);

        if (head.equals(syntax.parallelKeyword)) {
            String problem = null;
            if (argArray.length > 0) {
                problem = "line " + line.number + ": trailing tokens after '"
                        + syntax.parallelKeyword + "': " + join(argArray);
            } else if (!blockOpen) {
                problem = "line " + line.number + ": '" + syntax.parallelKeyword
                        + "' needs a block-open, e.g. '" + syntax.parallelKeyword
                        + " " + syntax.blockOpen + "'";
            }
            return new LineInfo(Kind.PARALLEL, head, argArray, problem);
        }
        if (head.equals(syntax.repeatKeyword)) {
            String problem = null;
            if (argArray.length == 0 || !isInteger(argArray[0])) {
                problem = "line " + line.number + ": " + syntax.repeatKeyword
                        + " needs a count, e.g. '" + syntax.repeatKeyword
                        + " 3 " + syntax.blockOpen + "'";
            } else if (Long.parseLong(argArray[0]) < 0) {
                problem = "line " + line.number + ": " + syntax.repeatKeyword
                        + " count must not be negative: " + argArray[0];
            } else if (Long.parseLong(argArray[0]) > Integer.MAX_VALUE) {
                problem = "line " + line.number + ": " + syntax.repeatKeyword
                        + " count is too large: " + argArray[0];
            } else if (argArray.length > 1) {
                problem = "line " + line.number + ": trailing tokens after '"
                        + syntax.repeatKeyword + " " + argArray[0] + "': "
                        + joinTail(argArray);
            } else if (!blockOpen) {
                problem = "line " + line.number + ": '" + syntax.repeatKeyword
                        + " " + argArray[0] + "' needs a block-open, e.g. '"
                        + syntax.repeatKeyword + " " + argArray[0] + " "
                        + syntax.blockOpen + "'";
            }
            return new LineInfo(Kind.REPEAT, head, argArray, problem);
        }
        if (head.equals(syntax.waitKeyword)) {
            String problem = null;
            if (argArray.length == 0 || !isInteger(argArray[0])) {
                problem = "line " + line.number + ": " + syntax.waitKeyword
                        + " needs milliseconds, e.g. '" + syntax.waitKeyword + " 500'";
            } else if (Long.parseLong(argArray[0]) < 0) {
                problem = "line " + line.number + ": " + syntax.waitKeyword
                        + " milliseconds must not be negative: " + argArray[0];
            } else if (argArray.length > 1 || blockOpen) {
                problem = "line " + line.number + ": trailing tokens after '"
                        + syntax.waitKeyword + " " + argArray[0] + "'";
            }
            return new LineInfo(Kind.WAIT, head, argArray, problem);
        }

        String problem = null;
        if (blockOpen && verbs.has(head)) {
            problem = "line " + line.number + ": unexpected '" + syntax.blockOpen
                    + "' after verb '" + head + "'";
        } else {
            // Unknown verb, or a typed verb with a bad argument
            // (e.g. "spinup fast" for registerInt): validateArgs
            // reports both, check adds the line number. Untyped
            // verbs accept any arguments, as before.
            String detail = verbs.validateArgs(head, argArray);
            if (detail != null) {
                problem = "line " + line.number + ": " + detail;
            }
        }
        return new LineInfo(Kind.VERB, head, argArray, problem);
    }

    private static String[] tokens(ScriptSyntax syntax, String line) {
        List<String> tokens = new ArrayList<>();
        for (String part : line.split(syntax.argSeparator)) {
            String token = part.trim();
            if (!token.isEmpty()) {
                tokens.add(token);
            }
        }
        return tokens.toArray(new String[0]);
    }

    private static String join(String[] values) {
        StringBuilder joined = new StringBuilder();
        for (String value : values) {
            if (joined.length() > 0) joined.append(' ');
            joined.append(value);
        }
        return joined.toString();
    }

    private static String joinTail(String[] values) {
        StringBuilder joined = new StringBuilder();
        for (int i = 1; i < values.length; i++) {
            if (joined.length() > 0) joined.append(' ');
            joined.append(values[i]);
        }
        return joined.toString();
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

    private static List<Line> cleanLines(ScriptSyntax syntax, String text) {
        List<Line> lines = new ArrayList<>();
        String[] rawLines = text.split("\\R");
        String block = syntax.blockComment;
        boolean inBlock = false;
        int blockStartLine = 0;
        for (int i = 0; i < rawLines.length; i++) {
            String raw = rawLines[i];
            StringBuilder kept = new StringBuilder();
            int pos = 0;
            while (pos < raw.length()) {
                if (inBlock) {
                    int end = block.isEmpty() ? -1 : raw.indexOf(block, pos);
                    if (end < 0) {
                        pos = raw.length();
                    } else {
                        inBlock = false;
                        pos = end + block.length();
                    }
                } else {
                    int start = block.isEmpty() ? -1 : raw.indexOf(block, pos);
                    int lineComment = raw.indexOf(syntax.comment, pos);
                    if (lineComment >= 0 && (start < 0 || lineComment < start)) {
                        kept.append(raw, pos, lineComment);
                        pos = raw.length();
                    } else if (start >= 0) {
                        kept.append(raw, pos, start);
                        inBlock = true;
                        blockStartLine = i + 1;
                        pos = start + block.length();
                    } else {
                        kept.append(raw, pos, raw.length());
                        pos = raw.length();
                    }
                }
            }
            String line = kept.toString().trim();
            if (!line.isEmpty()) {
                lines.add(new Line(line, i + 1));
            }
        }
        if (inBlock) {
            lines.add(new Line("\u0000unclosed-block-comment", blockStartLine));
        }
        return lines;
    }

    /**
     * Parses lines until the matching block-close (or end of input at the
     * top level, where {@code openingLine} is 0). Assumes check() passed.
     */
    private static List<Command> parseBlock(VerbRegistry verbs, ScriptSyntax syntax,
                                            List<Line> lines, int[] index,
                                            int openingLine) {
        List<Command> steps = new ArrayList<>();
        while (index[0] < lines.size()) {
            Line line = lines.get(index[0]++);
            LineInfo info = analyze(verbs, syntax, line);
            if (info.problem != null) {
                throw new IllegalArgumentException(info.problem);
            }
            switch (info.kind) {
                case CLOSE:
                    if (openingLine == 0) {
                        throw new IllegalArgumentException("line " + line.number
                                + ": '" + syntax.blockClose + "' with no open block");
                    }
                    return steps;
                case PARALLEL: {
                    List<Command> inner = parseBlock(verbs, syntax, lines, index,
                            line.number);
                    steps.add(new ParallelStreamGroup(inner));
                    break;
                }
                case REPEAT: {
                    int times = Integer.parseInt(info.args[0]);
                    int start = index[0];
                    // Skip the block by counting braces, without invoking
                    // any verb factories; then replay it exactly `times`
                    // times so factories run once per built step.
                    skipBlock(verbs, syntax, lines, index, line.number);
                    for (int i = 0; i < times; i++) {
                        int[] replay = {start};
                        steps.addAll(parseBlock(verbs, syntax, lines, replay,
                                line.number));
                    }
                    break;
                }
                case WAIT:
                    steps.add(Streams.waitMs(Long.parseLong(info.args[0])));
                    break;
                case VERB:
                    try {
                        steps.add(verbs.create(info.head, info.args));
                    } catch (RuntimeException e) {
                        throw new IllegalArgumentException("line " + line.number
                                + ": verb '" + info.head + "' failed: "
                                + e.getMessage(), e);
                    }
                    break;
            }
        }
        if (openingLine != 0) {
            throw new IllegalArgumentException("line " + openingLine
                    + ": unclosed block, missing '" + syntax.blockClose + "'");
        }
        return steps;
    }

    /** Advances past the matching block-close, counting nested blocks. */
    private static void skipBlock(VerbRegistry verbs, ScriptSyntax syntax,
                                  List<Line> lines, int[] index, int openingLine) {
        int depth = 1;
        while (index[0] < lines.size()) {
            Line line = lines.get(index[0]++);
            LineInfo info = analyze(verbs, syntax, line);
            if (info.kind == Kind.PARALLEL || info.kind == Kind.REPEAT) {
                depth++;
            } else if (info.kind == Kind.CLOSE) {
                depth--;
                if (depth == 0) return;
            }
        }
        throw new IllegalArgumentException("line " + openingLine
                + ": unclosed block, missing '" + syntax.blockClose + "'");
    }
}
