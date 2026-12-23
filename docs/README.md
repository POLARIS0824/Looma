English · [简体中文](README.zh-CN.md)

# Looma documentation

Start with the tutorial, then use the guides for specific tasks.

## Tutorial

- [Getting started](getting-started.md) walks you through connecting a vault, writing a linked note, and searching by meaning.

## Guides

- [Ask your notes with Agent](guides/agent.md) shows how to run on-device Gemma 4 or cloud API providers, manage skills, and chat with the vault.
- [Sync with R2 or S3](guides/sync.md) explains how to set up two-way vault sync, Obsidian Remotely Save compatibility, and the S3 image bed.
- [Use Looma with Obsidian](guides/obsidian.md) explains how to share one vault between a computer and a phone.

## Background

- [Architecture](architecture.md) explains the package layout, module boundaries, data flow, and design decisions.
- [FAQ](faq.md) answers questions about permissions, privacy, limits, and supported devices.
- [Changelog](../CHANGELOG.md) lists changes by release.

## For contributors

- [Contributing guide](../CONTRIBUTING.md) explains how to report bugs, run checks, and open a pull request.
- [Android README](../android/README.md) lists build, test, and lint commands in Chinese.
- [Design rules](../android/DESIGN.md) defines color, typography, shape, and motion rules in Chinese.

## Sample vault

[`sample-vault/`](sample-vault) contains 14 Chinese demo notes and 2 custom Agent skills (`.looma/skills/`). The notes use wiki links, tags, tasks, tables, LaTeX math, code blocks, and an embedded image, and include unlinked related pairs for trying **Weave connections** and **Agent**. Copy the folder to `Documents/` on a phone to try Looma.
