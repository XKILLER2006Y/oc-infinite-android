# UI

One Activity, Compose Material 3, no navigation library. State lives in one `AppViewModel`; screens swap with a short slide plus fade, or a plain cross-fade when the system asks for reduced motion.

## Screens

| Screen | Purpose |
|---|---|
| Connect | Engine card (start / stop / status), address + token, pairing link, saved servers |
| Sessions | Search, project avatars, live session rows, create, rename, delete |
| Chat | Streaming transcript, tool cards, permission banner, composer |
| Terminal | Real VT grid over the engine's PTY, key bar, copy/paste |
| Sheets | Engine, Infinite, Settings, Model, Agent, Servers, Help |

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

Type: one ramp, not a pile of one-off sizes. Display 48/40/34, headline 30/26/22,
title 20/16/14, body 16/15/13, label 14/12/10. Display and headline sizes carry
negative tracking (−1.6 to −0.4 sp) and one semibold weight; body text is normal
weight and never below 13 sp. Metadata is the exception: monospace, 10–11 sp,
uppercase, wide tracking. That pairing is the voice — soft text, technical
labels.

Surfaces: flat fills, 1 dp `outlineVariant` hairlines, 20–24 dp radii. Depth
comes from two static radial washes in `OcBackdrop`, never from shadows.
Project avatars are deterministic: the first letter of the project over one of
nine tones chosen by the project name's hash, so a folder keeps its colour
across sessions and reinstalls.

## Interaction rules

- Touch targets: 44 dp minimum on anything tappable, 48 dp for the search field,
  composer and primary actions. Terminal key caps sit at 38 dp with 12 dp
  horizontal padding so adjacent keys never fuse.
- Motion is gated: every decorative loop (status pulse, shimmer, terminal
  cursor, screen transition) checks `ValueAnimator.areAnimatorsEnabled()` and
  holds still when reduced motion or battery saver is on. Nothing animates
  forever for its own sake.
- The composer is the only elevated surface in chat; everything else is flat with a hairline border.
- Tool output is collapsed by default. A tool card shows name, status dot, one-line title, and expands to input/output.
- Reasoning is collapsed and labelled, never rendered as body text.
- Answers render the way models write them: bold, italic, inline code and strikethrough; links are tappable (markdown links, angle links and bare URLs, with prose punctuation trimmed); ordered lists keep their numbers; nesting becomes depth; quotes get a lime rail; rules become a hairline. Pipe tables render as a scrollable grid with the alignment the separator asked for. A code block longer than 26 lines collapses to 20 with a Show-all control, and Copy is always one tap away.
- Permissions interrupt: one banner, three decisions sized for a thumb, no modal.
- Busy is always visible: a dot in the header, a working row at the end of the transcript, and a stop button replacing send.
- The terminal states its own health: a status rail above the grid reads
  connected (with the working directory), connecting, or the engine's error, and
  the cursor only blinks when motion is welcome.
- Reliability is visible, not implied: Settings shows whether Android treats the
  app as exempt from battery optimization and offers the request when it does
  not, because a foreground service is only half of what keeps the engine alive
  on OEM builds.
- The terminal remembers: 2,000 rows of scrollback with their colours. Drag
  vertically to travel into history, a `↓ N` pill shows the distance, and one tap
  or a keystroke returns to live output. The cursor is hidden while reading the
  past, because it belongs to the present. Shrinking the screen (keyboard open)
  keeps the cursor visible and moves the lines it displaces into scrollback, the
  way a desktop terminal does.
- Terminal text size is a first-class control: `A−`/`A+` in the key bar steps it
  between 9 and 20 sp and the choice survives restarts. Copy hands over the whole
  transcript (scrollback plus screen) with trailing blanks trimmed, not just the
  visible page.
- Errors stay inline (banner above the transcript), never a toast for something that changes the screen.
