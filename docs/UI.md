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
| background | `#070908` | `#F7FAF5` |
| surface | `#0C100E` | `#FFFFFF` |
| surfaceContainer | `#111714` | `#F1F6EE` |
| surfaceContainerHigh | `#16201B` | `#EAF1E6` |
| primary (Infinite) | `#C6FF4A` | `#356F00` |
| secondary | `#4FE3B0` | `#00795F` |
| outline | `#2A3830` | `#D3DFD3` |
| outlineVariant | `#1C2621` | `#E6EEE3` |

Accents: Infinite (lime/mint), Aurora (ice/violet), Solar (amber/rose), Mono
(paper/graphite). Material You is opt-in and off by default so the brand holds.

Type: default sans with negative tracking on display/title sizes, and a
monospace 10–11 sp uppercase label used for every metadata line. That pairing is
the whole voice: soft text, technical labels.

Surfaces: flat fills, 1 dp `outlineVariant` hairlines, 20–24 dp radii. Depth
comes from two static radial washes in `OcBackdrop`, never from shadows.

## Interaction rules

- The composer is the only elevated surface in chat; everything else is flat with a hairline border.
- Tool output is collapsed by default. A tool card shows name, status dot, one-line title, and expands to input/output.
- Reasoning is collapsed and labelled, never rendered as body text.
- Permissions interrupt: one banner, three decisions, no modal.
- Busy is always visible: a dot in the header, a working row at the end of the transcript, and a stop button replacing send.
- Errors stay inline (banner above the transcript), never a toast for something that changes the screen.
