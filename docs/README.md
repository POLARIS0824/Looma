# Looma documentation

Start with the tutorial, then use the guides for specific tasks.

## Tutorial

- [Getting started](getting-started.md) walks you through connecting a vault, writing a linked note, and searching by meaning.

## Guides

- [Ask your notes with Agent](guides/agent.md) shows how to add a model provider and chat with the vault.
- [Use Looma with Obsidian](guides/obsidian.md) explains how to share one vault between a computer and a phone.

## Background

- [Architecture](architecture.md) explains the package layout, data flow, and design decisions.
- [FAQ](faq.md) answers questions about permissions, privacy, limits, and supported devices.

## Legacy guides (v0.2.0 to v0.3.0)

The original **Ask** vault agent and two-way R2 and S3 vault sync shipped in v0.2.0 to v0.3.0 and were removed in 0.4.0. Their guides stay here for reference. For the current vault assistant, see [Ask your notes with Agent](guides/agent.md).

- [Sync with R2 or S3 (Legacy)](guides/sync.md) documents legacy two-way sync and the active **S3 image bed**.
- [Set up Ask (Legacy)](guides/ask.md) documents the original vault agent, model backends, and custom skills.

## For contributors

- [Contributing guide](../CONTRIBUTING.md) explains how to report bugs, run checks, and open a pull request.
- [Android README](../android/README.md) lists build, test, and lint commands in Chinese.
- [Design rules](../android/DESIGN.md) defines color, typography, shape, and motion rules in Chinese.

## Sample vault

[`sample-vault/`](sample-vault) contains eight notes that use links, tags, tasks, tables, math, and code. Copy it to `Documents/` on a phone to try Looma.
