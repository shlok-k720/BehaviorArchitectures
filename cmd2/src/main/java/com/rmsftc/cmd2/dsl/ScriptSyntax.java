package com.rmsftc.cmd2.dsl;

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

        public Builder comment(String comment) { this.comment = comment; return this; }
        /** Multiline comment delimiter (default triple-quote). Empty disables. */
        public Builder blockComment(String delimiter) { this.blockComment = delimiter; return this; }
        public Builder parallelKeyword(String keyword) { this.parallelKeyword = keyword; return this; }
        public Builder repeatKeyword(String keyword) { this.repeatKeyword = keyword; return this; }
        public Builder waitKeyword(String keyword) { this.waitKeyword = keyword; return this; }
        public Builder blockOpen(String open) { this.blockOpen = open; return this; }
        public Builder blockClose(String close) { this.blockClose = close; return this; }
        /** Regex for splitting arguments, e.g. "," or "\\s*,\\s*". */
        public Builder argSeparator(String regex) { this.argSeparator = regex; return this; }

        public ScriptSyntax build() {
            return new ScriptSyntax(this);
        }
    }
}
