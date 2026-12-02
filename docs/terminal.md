# Terminal

The terminal is a real PTY inside Debian, not a fake command runner.

## How it works

`TerminalSession` starts:

```sh
script -q -f -c "bash -l" /dev/null
```

inside proot. `script` allocates a pseudo-terminal, so bash sees a TTY. Line editing,
history, colours, `nano`, `less`, and curses programs behave normally.

Output is read as raw bytes, split into lines, stripped of ANSI escape sequences, and
kept in a 2000-line buffer. Input is written to the process stdin with `\r`.

## Keyboard layout

Early builds left a large gap between the keyboard and the input field. The fix has four
parts:

1. `android:windowSoftInputMode="adjustResize"` on `MainActivity`.
2. `enableEdgeToEdge()` with a transparent navigation bar.
3. A single `imePadding()` on the terminal input area — never two.
4. The bottom navigation bar hides while the IME is visible.

The input field also calls `BringIntoViewRequester.bringIntoView()` when it gains focus,
which handles small screens and split-screen mode.

## Key row

Above the input:

- **Ctrl C** — interrupt the foreground process.
- **Tab** — completion.
- **Esc** — leave insert mode in vim.
- **↑ / ↓** — command history.
- **← / →** — cursor movement.
- **Clear** — clear the local buffer only.

## Tips

- Use `apt update && apt upgrade` sparingly; it is slow under proot.
- `passwd` sets the root password used by SSH password authentication.
- `ssh-keygen` and `~/.ssh/authorized_keys` work normally for key auth.
- Long-running commands should go through PM2 or supervisor, not the terminal, so they
  survive app backgrounding.
- If the shell exits, the Terminal screen shows the exit code; use the refresh button to
  start a new session.

## Troubleshooting

| Symptom | Fix |
| --- | --- |
| No prompt | Debian is not installed, or the shell crashed; tap refresh |
| Keyboard covers input | Ensure the activity uses `adjustResize` and only one `imePadding` |
| Garbled output | A full-screen program is drawing; resize or restart the session |
| Command not found | The runtime is not installed or not on `PATH`; check Services → Runtimes |
| Terminal slow | proot adds overhead; avoid huge directory listings |
