# .auto file format + IDE support

Text autos use the `.auto` extension. One step per line, `#` comments,
`parallel { }`, `repeat N { }`, `wait <ms>`, and your registered verbs.

## VS Code
Copy this folder to `~/.vscode/extensions/behavior-architectures-auto`
(or package with `vsce package`), reload, and `.auto` files get syntax
highlighting, bracket matching, and snippets.

## IntelliJ / Android Studio
Settings → Editor → File Types → + : name `BA Auto`, pattern `*.auto`,
line comment `#`, keywords `parallel repeat wait`.

## Checking
`TextScript.check(verbs, text)` returns problems (unknown verbs, bad
counts, unbalanced blocks) — run it in a unit test over every `.auto`
file in your project so a typo fails the build, not the match.
