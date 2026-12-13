package com.rmsftc.cmd2.dsl;

import com.rmsftc.cmd2.validation.Validate;

import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * The characters and keywords a text script uses. Defaults:
 * {@code #} line comments, triple-quote multiline comments (like Python),
 * {@code parallel { }}, {@code repeat N { }},
 * {@code wait <ms>}, whitespace between arguments.
 *
 * <pre>
 * ScriptSyntax syntax = ScriptSyntax.builder()
 *         .comment("//")
 *         .parallelKeyword("together")
 *         .repeatKeyword("again")
 *         .waitKeyword("pause")
 *         .blockOpen("[")
 *         .blockClose("]")
 *         .argSeparator(",")
 *         .build();
 * Stream&lt;Boolean&gt; auto = TextScript.parse(verbs, syntax, text);
 * </pre>
 */
public final class ScriptSyntax {
    public final String comment;
    /** Delimiter opening and closing a multiline comment. Default triple-quote. */
    public final String blockComment;
    public final String parallelKeyword;
    public final String repeatKeyword;
    public final String waitKeyword;
    public final String blockOpen;
    public final String blockClose;
    /** Regex splitting a line into verb + args. Default whitespace. */
    public final String argSeparator;

    private ScriptSyntax(Builder builder) {
        this.comment = builder.comment;
        this.blockComment = builder.blockComment;
        this.parallelKeyword = builder.parallelKeyword;
        this.repeatKeyword = builder.repeatKeyword;
        this.waitKeyword = builder.waitKeyword;
        this.blockOpen = builder.blockOpen;
        this.blockClose = builder.blockClose;
        this.argSeparator = builder.argSeparator;
    }

    public static ScriptSyntax defaults() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private String comment = "#";
        private String blockComment = "'''";
        private String parallelKeyword = "parallel";
        private String repeatKeyword = "repeat";
        private String waitKeyword = "wait";
        private String blockOpen = "{";
        private String blockClose = "}";
        private String argSeparator = "\\s+";

        public Builder comment(String comment) {
            this.comment = Validate.name(comment, "ScriptSyntax comment");
            return this;
        }

        /** Multiline comment delimiter (default triple-quote). Empty disables. */
        public Builder blockComment(String delimiter) {
            this.blockComment = Validate.notNull(
                    delimiter, "ScriptSyntax blockComment (pass \"\" to disable)");
            return this;
        }

        public Builder parallelKeyword(String keyword) {
            this.parallelKeyword = Validate.name(keyword, "ScriptSyntax parallelKeyword");
            return this;
        }

        public Builder repeatKeyword(String keyword) {
            this.repeatKeyword = Validate.name(keyword, "ScriptSyntax repeatKeyword");
            return this;
        }

        public Builder waitKeyword(String keyword) {
            this.waitKeyword = Validate.name(keyword, "ScriptSyntax waitKeyword");
            return this;
        }

        public Builder blockOpen(String open) {
            this.blockOpen = Validate.name(open, "ScriptSyntax blockOpen");
            return this;
        }

        public Builder blockClose(String close) {
            this.blockClose = Validate.name(close, "ScriptSyntax blockClose");
            return this;
        }

        /** Regex for splitting arguments, e.g. "," or "\\s*,\\s*". */
        public Builder argSeparator(String regex) {
            Validate.name(regex, "ScriptSyntax argSeparator");
            try {
                Pattern.compile(regex);
            } catch (PatternSyntaxException e) {
                throw new IllegalArgumentException(
                        "ScriptSyntax argSeparator is not a valid regex (was \""
                                + regex + "\"): " + e.getDescription()
                                + "; pass e.g. \"\\s+\" for whitespace", e);
            }
            this.argSeparator = regex;
            return this;
        }

        public ScriptSyntax build() {
            return new ScriptSyntax(this);
        }
    }
}
