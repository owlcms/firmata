# Development Guidance

## Shell

Development is on macOS, and the shell is zsh, not bash. Commands that work in bash can fail in zsh:

- A glob that matches nothing is an error (`no matches found`) instead of being passed through. Quote patterns meant for the command, such as `git ls-files '*.java'` or `find . -name '*.java'`.
- Unquoted variables are not split into words. Use an array when a variable holds several arguments.
- Put text containing `!` in single quotes.

For anything longer than a one-liner, write a script with a bash shebang and run it with `bash script.sh`.

## Git Commits

- Never add a Copilot `Co-authored-by` trailer to a commit message.

## Vaadin Concurrency

- Never perform blocking work on the Vaadin UI thread or inside `ui.access(...)`. Run network requests, device I/O, and other blocking work in a background worker.
- Capture the `UI` on the UI thread and pass it explicitly to background work. Do not call `UI.getCurrent()` from a worker thread.
- Use `ui.access(...)` only to apply the completed result to components, and keep that block as short as possible.
- Treat `ui.access(...)` as a sequencing mechanism, not a reentrant lock. Calling `ui.access(...)` from code already executing in `ui.access(...)` queues the inner block for later execution; it does not mean that the inner block already owns the UI lock. Avoid nested calls.

## Translations

- Every user-interface text is a lookup: `Translator.translate("Firmata.Something")`.
- The texts are in `src/main/resources/i18n/translation4.csv`, which belongs to this repository: change it directly. A new key gets a row with all its languages.
- `TranslatorTest` checks that each key looked up by `MainView` has a text.
- The language follows each browser, unless `OWLCMS_LOCALE` (for example `fr`) sets it for all of them.
