# Scheduled jobs

AndroidVPS runs cron commands inside Debian. Open **Services → Schedules** to manage them.

## Create a job

1. Tap **Add job**.
2. Give it a name.
3. Pick a preset or type a five-field cron schedule.
4. Enter the command and, optionally, a working directory. The default is `/root`.
5. Tap **Create**.

The first job installs Debian's `cron` package if it is missing. Later jobs reuse it.

## Schedule format

| Field | Values |
| --- | --- |
| Minute | `0`–`59` |
| Hour | `0`–`23` |
| Day of month | `1`–`31` |
| Month | `1`–`12` |
| Weekday | `0`–`7` (Sunday is `0` or `7`) |

`*` means every value, `*/5` means every five, and `1-5` means a range. Presets cover every
minute, every five minutes, hourly, daily at 03:00, weekly on Monday, and monthly on the 1st.

Examples:

```text
* * * * *        every minute
*/15 * * * *     every fifteen minutes
0 3 * * *        daily at 03:00
0 3 * * 1        Mondays at 03:00
0 3 1 * *        the first day of each month at 03:00
```

## What runs

Each enabled job gets two files inside Debian:

- `/etc/cron.d/avps-<id>`: the schedule. Do not edit it; the app overwrites it.
- `/root/.avps/jobs/avps-<id>.sh`: the runner script with your command.

The runner changes to the working directory, appends a timestamp line and the command
output to `/root/.avps/logs/jobs/<id>.log`, and rotates that log at 2 MB (`<id>.log.1`).
The command runs with `PATH` including `/usr/local/bin`, so `php`, `composer`, `node`, `pm2`,
and other tools installed by the app are available.

Cron starts with the server and stops with it. Jobs do not run while the server is stopped.
Cron rereads `/etc/cron.d` within a minute, so a new or changed job starts on the next
matching minute without a restart.

## Pause, run now, log

- **Pause** stops the schedule and removes its crontab file. The job stays in the list.
- **Run now** executes the command immediately and appends the output to the job log.
- **Log** shows the last 80 lines, including the timestamp of each cron run.

## Limits

- The minimum interval is one minute; cron has no seconds field.
- There is no overlap protection. If a command runs longer than its interval, the next run
  starts while the previous one is still going. Use a lock file in the command if that
  matters, for example `flock -n /root/.avps/backup.lock /root/bin/backup.sh`.
- Jobs run as root inside the proot userland, with the same access as the terminal.
- Job definitions are not part of a project backup yet. Export the manifest for projects and
  recreate schedules manually after a reinstall.
