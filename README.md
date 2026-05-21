# STS Agent

LLM-powered AI assistant mod for Slay the Spire.

## Overview

- AI chat overlay inside the game
- Game state analysis and play suggestions
- Autonomous play through MCPTheSpire
- Short-term chat history plus run memory
- OpenAI-compatible endpoint support

## Public Notes

- The repository does not contain real API keys.
- `Endpoint` can be a full OpenAI-compatible URL or just a host name.
- `API Key` and `Model` are configured locally in game.
- If you use a custom provider, keep the URL and key private.
- Your settings are saved by the mod into the game's `preferences/STSAgent/config.properties` file.
- The default memory path is relative to your home directory, not the repository.
- Relative paths entered in the settings are normalized before they are saved.

## Requirements

- Slay the Spire
- [ModTheSpire](https://github.com/kiooeht/ModTheSpire)
- [BaseMod](https://github.com/daviscook477/BaseMod)
- [MCPTheSpire](https://github.com/ifree/MCPTheSpire) for autonomous play
- Java 8+
- Maven 3.x

## Install

### Build

```bash
mvn package
```

The built jar is copied to `../_ModTheSpire/mods/STSAgent.jar`.

### Configure

The first launch creates:

```text
SlayTheSpire/preferences/STSAgent/config.properties
```

Use placeholder values like this:

```properties
llm.baseUrl=https://your-openai-compatible-endpoint/v1
llm.apiKey=sk-your-api-key-here
llm.model=your-model-name
```

The in-game Settings dialog can also edit endpoint, key, and model.

## Usage

### Hotkeys

| Key | Action |
|-----|--------|
| F8 | Toggle chat overlay |
| F9 | Quick analyze current state |

### Buttons

| Button | Description |
|--------|-------------|
| Play | Start autonomous play |
| Analyze | Get detailed strategic analysis |
| Tip | Get a short combat suggestion |
| Clear | Clear chat and memory |
| Settings | Open AI settings |
| CJK | Open the text input dialog |

### AI Response Display

- Responses are rendered line by line
- Scene-specific decisions use different colors
- Important decisions can be highlighted in white, green, or purple
- Long model output is shortened to keep the overlay readable
- Model errors stop retrying and are shown directly

## Configuration

```properties
# LLM
llm.apiKey=
llm.baseUrl=https://api.openai.com/v1
llm.model=gpt-5.5

# MCP
mcp.serverUrl=http://127.0.0.1:8080

# UI
ui.overlayOpacity=0.85

# Hotkeys
hotkey.toggle=131
hotkey.analyze=132

# Memory
memory.knowledgeDir=~/.stsagent/knowledge
memory.summaryLimit=12
```

## OpenAI-Compatible Providers

Examples:

```properties
llm.baseUrl=https://api.openai.com/v1
llm.model=gpt-5.5
```

```properties
llm.baseUrl=https://api.anthropic.com/v1
llm.model=claude-3-5-sonnet-20241022
```

```properties
llm.baseUrl=http://localhost:11434/v1
llm.model=llama3.2
```

## Build Notes

The mod depends on the local Slay the Spire runtime jar:

- `desktop-1.0.jar`
- `ModTheSpire.jar`
- `BaseMod.jar`

The game jar comes from the user's local Steam install. Public releases should not redistribute it.
Normal players should use the GitHub release jar instead of rebuilding from source.

## Release

GitHub Actions release page:

`https://github.com/sikuai2333/STSAgent/releases`

For normal use, download the release jar and drop it into ModTheSpire's mods folder.
You do not need to rebuild the project unless you are changing the source code.
If you only want to play, the release jar is enough.

## Changelog

See [CHANGELOG.md](CHANGELOG.md).

## License

MIT License

## Third-Party Notes

- This project itself is MIT licensed.
- ModTheSpire, BaseMod, and MCPTheSpire are permissive upstream projects.
- Keep upstream license and copyright notices when redistributing.
- Do not bundle the Slay the Spire game executable or assets.

## Acknowledgments

- [Slay the Spire](https://www.megacrit.com/) by Mega Crit Games
- [ModTheSpire](https://github.com/kiooeht/ModTheSpire)
- [BaseMod](https://github.com/daviscook477/BaseMod)
- [MCPTheSpire](https://github.com/ifree/MCPTheSpire)
