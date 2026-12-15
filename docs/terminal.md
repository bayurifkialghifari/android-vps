# Terminal

The terminal is a real PTY inside Debian, not a fake command runner.

## How it works

`TerminalSession` starts:

```sh
script -q -f -c "bash -l" /dev/null
```

inside proot. Project terminals use `bash -i` instead so they keep the project folder as
the working directory and the project's `PATH` instead of the login profile's defaults.
`script` allocates a pseudo-terminal, so bash sees a TTY. Line editing,
history, colours, `nano`, `less`, and curses programs behave normally.

Output is read as raw bytes and kept in a 2000-line scrollback buffer. The renderer
understands ANSI SGR sequences instead of stripping them, so `ls --color`, `git status`,
`grep --color`, prompts, and other coloured tools keep their styling:

- bold, dim, italic, underline, inverse, and strikethrough;
- the 16 basic colours, 256-colour palettes, and 24-bit true colour;
- a carriage return (`\r`) rewrites the current line, so progress bars such as `curl`
  and `apt` update in place instead of filling the buffer;
- a backspace (`\b`) deletes one character.

Input is written to the process stdin with `\r`.

## Project terminals

**Projects → Terminal** opens the same PTY shell with a different working directory and
environment. The shell starts in the project folder and receives the project's `PATH`,
`PORT`, `HOST`, `NODE_ENV`, and `PHP_BIN`, so the selected runtime version is already
first on `PATH`.

Use it for setup and interactive commands:

```sh
npm install
python3 -m venv .venv && . .venv/bin/activate
pip install -r requirements.txt
python bot.py          # type the token when prompted
```

Each project terminal has its own scrollback and lives until you tap **Close** or press
back. Closing it kills that shell only; the global terminal and other projects are not
affected. For shared-storage projects the shell still sees `node_modules` and `.venv`
through internal bind mounts, so `npm install` and `python3 -m venv` work despite the
shared filesystem having no symlink support.

## Keyboard layout

Early builds left a large gap between the keyboard and the input field. The fix has four
parts:

1. `android:windowSoftInputMode="adjustResize"` on `MainActivity`.
2. `enableEdgeToEdge()` with a transparent navigation bar.
3. A single `imePadding()` on the terminal input area — never two.
4. The bottom navigation bar hides while the IME is visible.

The input field also calls `BringIntoViewRequester.bringIntoView()` when it gains focus,
which handles small screens and split-screen mode.

## Toolbar

- **Copy** copies the whole scrollback to the clipboard.
- **Hide keyboard** dismisses the IME without leaving the screen.
- **Restart** stops the session and starts a fresh bash.

The output is selectable: long-press to select text, then use Android's copy action.

## Key row

Above the input:

- **Ctrl C** — interrupt the foreground process.
- **Ctrl D** — end input / log out of the shell.
- **Ctrl Z** — suspend the foreground process.
- **Ctrl L** — clear the screen and redraw the prompt.
- **Tab** — completion.
- **Esc** — leave insert mode in vim.
- **↑ / ↓** — command history.
- **← / →** — cursor movement.
- **Home / End** — jump to the start or end of the line.
- **PgUp / PgDn** — scroll the terminal view.
- **Paste** — paste the clipboard at the cursor.
- **A- / A+** — shrink or grow the terminal font (9–22 sp, remembered between launches).
- **Clear** — clear the local buffer only.

The key row scrolls horizontally; swipe it to reach the less common keys.

## Scrolling

The view follows new output while it is at the bottom. Swipe up to read older lines and it
stops following, so long-running output does not pull the view away. Scroll back to the
bottom to resume following.

## Tips

- Use `apt update && apt upgrade` sparingly; it is slow under proot.
- `passwd` sets the root password used by SSH password authentication.
- `ssh-keygen` and `~/.ssh/authorized_keys` work normally for key auth.
- Long-running commands should go through PM2 or supervisor, not the terminal, so they
  survive app backgrounding.
- If the shell exits, the Terminal screen shows the exit code; use the restart button to
  start a new session.
- Shared projects are visible at `/mnt/projects`; see [projects.md](projects.md).

## Troubleshooting

| Symptom | Fix |
| --- | --- |
| No prompt | Debian is not installed, or the shell crashed; tap restart |
| Keyboard covers input | Ensure the activity uses `adjustResize` and only one `imePadding` |
| Garbled output | A full-screen program is drawing; resize or restart the session |
| Colours look wrong | Update to 0.7.0 or newer; older builds strip ANSI |
| Command not found | The runtime is not installed or not on `PATH`; check Services → Runtimes |
| Terminal slow | proot adds overhead; avoid huge directory listings |
