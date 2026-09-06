# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

A Go port of [ZitelAutoFrequency](https://github.com/Mahdi0024/ZitelAutoFrequency) (originally
C#/.NET). It logs into a Zitel LTE modem's local admin JSON API, tries each candidate EARFCN
frequency, measures download speed on each with a built-in multi-connection HTTP download test, and
locks the radio onto whichever was fastest.

**WARNING: do not run this binary.** Executing it changes the modem's locked frequency and briefly
drops the internet connection on every frequency it tries. The prebuilt
`zitelautofreq-linux-arm64` / `zitelautofreq-windows-amd64.exe` binaries in this repo are build
artifacts only — never execute them as part of a task.

## Build

```
CGO_ENABLED=0 GOOS=linux GOARCH=arm64 go build -ldflags="-s -w" -o zitelautofreq-linux-arm64 .
```

Target platform is a Raspberry Pi (linux/arm64) even though development may happen on Windows —
keep `GOOS=linux GOARCH=arm64` when rebuilding the deployed binary.

There are no automated tests in this repo currently.

## Architecture

- `main.go` — orchestration: parses flags, logs in, reads current cell/frequency, tests download
  speed on the current frequency plus each candidate in `--frequencies`, then locks onto whichever
  scored highest. Each frequency is measured `--test-runs` times and scored by its **fastest** run:
  throughput noise is one-sided (nothing makes a link measure faster than it is), so the maximum is
  the best capacity estimate — do not switch this to a mean or median without re-measuring.
  `waitForInternet` polls a TCP dial (`--wait-host`) to detect reconnection after each frequency
  change instead of ICMP ping (see below), then pauses `--settle` before measuring — a link that
  has just re-attached is still ramping up, and measuring immediately would bias every candidate
  against the starting frequency, which is measured on an already stable link.
- `internal/zitel` — client for the modem's `cgi-bin/http.cgi` JSON API: session login (salt +
  MD5/SHA-256 hashed password), reading current cell info (`GET_LTE_STATUS` fallback when no cell
  is locked), and setting/locking a frequency (`LOCK_ONE_CELL`). Command codes and request/response
  shapes are in `models.go`; only the subset needed for login and frequency locking is implemented.
- `internal/speedtest` — native HTTP-based download speed test: opens `--test-connections`
  concurrent GETs against a `--test-url` source, discards the response bodies (never buffered to
  disk), and returns aggregate bytes/sec. No external CLI dependency. Connection setup is deliberately
  outside the measured window: all connections are established, then a barrier releases them together
  and only then does the `--test-duration` clock and byte counting start, so the window is that much
  actual downloading. Do not collapse this back into a single request-scoped timeout — setup costs
  1.4–2.7s here and folding it in cost a third of the window.
  `--test-url` takes an ordered list: a source that cannot serve *every* connection is rejected and
  the next is tried, so all frequencies are measured at identical concurrency. The working source is
  sticky across measurements. Verified sources: the GitHub `large` release asset and the `ir.cdn.ir`
  mirror both serve 4 concurrent connections; `fsn1-speed.hetzner.com` answers 429 on concurrent
  downloads and `link.testfile.org` answers 403, so neither is usable.

## Key differences from the original C# implementation

- Uses a TCP dial (`net.DialTimeout`) instead of ICMP ping for `waitForInternet`, so it needs no
  raw-socket/root privileges.
- Address, credentials, candidate frequencies, and the speed-test source/concurrency/duration are
  CLI flags instead of hardcoded values (see README for the full flag table).
- Everything else — login/salt/hash flow, command codes, EARFCN/cell-id parsing, frequency-selection
  logic — mirrors the original 1:1. When changing behavior in `internal/zitel`, check against the
  original C# `ZitelUtilLib` client before deviating.

## Runtime requirements (for understanding, not for executing here)

- Network access to the modem's admin API (default `http://192.168.0.254/cgi-bin/http.cgi`).
- Network access to the speed-test URL (default a Hetzner speed-test file server).
