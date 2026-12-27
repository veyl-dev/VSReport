# VSReport

A lightweight player reporting system for Paper servers, developed by **Veyl Studio**.

**Current version: 1.0.2**

## Requirements
- Paper 1.21.11
- Java 21
- No external plugin dependencies

## Installation
1. Download `VSReport-1.0.2.jar` from the GitHub Actions build artifact or Releases.
2. Place it in your server's `plugins` folder.
3. Restart the server.
4. Customize `plugins/VSReport/config.yml` and `messages.yml` if needed.

Reports are stored in `plugins/VSReport/reports.yml` and persist across restarts.

## Commands
| Command | Description | Permission |
|---|---|---|
| `/report <player> <reason>` | Submit a report | `vsreport.use` |
| `/reports [page]` | View pending reports | `vsreport.staff` |
| `/reportclear [player]` | Clear all reports or a player's reports | `vsreport.staff` |

## Permissions
- `vsreport.use` — Submit player reports (default: true).
- `vsreport.staff` — Receive staff alerts, view reports, and clear reports (default: op).

Players with `vsreport.staff` cannot be reported through this command.

## Configuration
- `settings.cooldown-seconds` — Per-player cooldown (default: 60).
- `settings.max-reports-warning` — Staff warning threshold (default: 5).
- `settings.reports-per-page` — Reports per page (default: 5).
- `settings.sounds` — Toggle notification sounds.

All player-facing messages are configurable in `messages.yml`. MiniMessage and RGB colors are supported. The prefix is bold and has no surrounding brackets.

## Build
```bash
mvn clean package
```
Output: `target/VSReport-1.0.2.jar`.

## Credits
**Veyl Studio**