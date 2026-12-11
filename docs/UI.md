# UI

One Activity, Compose Material 3, no navigation library. State lives in one `AppViewModel`; screens swap with a fade.

## Screens

| Screen | Purpose |
|---|---|
| Connect | Engine card (start / stop / status), address + token, pairing link, saved servers |
| Sessions | Search, live session rows, create, rename, delete |
| Chat | Streaming transcript, tool cards, permission banner, composer |
| Shell | Bottom sheets: Engine, Infinite, Settings, Model, Agent, Servers, Help |

## Design tokens

| Token | Dark | Light |
|---|---|---|
| background | `#0B0D0C` | `#F6FAF3` |
| surface | `#101412` | `#FFFFFF` |
| surfaceContainer | `#141917` | `#F0F6EC` |
| primary (Infinite) | `#B8FF3C` | `#3F6B00` |
| secondary | `#38E1B0` | `#38E1B0` |
| outline | `#2C352F` | `#C9D4C6` |

Accents: Infinite, Cyan, Violet, Ember. Material You is opt-in and off by default so the brand holds.

## Interaction rules

- The composer is the only elevated surface in chat; everything else is flat with a hairline border.
- Tool output is collapsed by default. A tool card shows name, status dot, one-line title, and expands to input/output.
- Reasoning is collapsed and labelled, never rendered as body text.
- Permissions interrupt: one banner, three decisions, no modal.
- Busy is always visible: a dot in the header, a working row at the end of the transcript, and a stop button replacing send.
- Errors stay inline (banner above the transcript), never a toast for something that changes the screen.
