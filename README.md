# Rooms

Lockable 1v1 and 2v2 PvP rooms for Paper 26.1 and newer.

## Install

1. Open the **Actions** tab, pick the latest green build and download `Rooms-plugin`.
2. Unzip it and put the `.jar` in your server's `plugins` folder.
3. Restart the server.

To build it yourself you need Java 25 and Gradle 9.9.4: `gradle build`.

## Set up a room

1. Build your arena. For 1v1, leave one wall open. For 2v2, leave an entrance and add red concrete and blue concrete spots on the floor.
2. `/rooms wand` gives you the **Room setter** gold axe.
3. Left-click one corner and right-click the opposite corner. Include the walls and floor.
4. `/rooms create arena1 1v1nobuild`

| Preset | Players | Placing and breaking |
| --- | --- | --- |
| `1v1nobuild` | 2 | none |
| `1v1build` | 2 | only blocks placed during the match can be broken |
| `2v2nobuild` | 4 | none |
| `2v2build` | 4 | same as 1v1build |

## How a match works

- 1v1: when two players are fully inside, every opening in the sides and top turns to red stained glass.
- 2v2: the match starts once exactly two players stand on red concrete and two on blue. Then the openings turn to glass.
- 2v2: with more than two on a colour, or more than four inside, everyone inside sees **too many people** and nothing starts.
- After a short countdown they can fight.
- Outsiders can't get in, hit, or splash fighters. Fighters can't teleport out or run most commands.
- The match ends when one team has died or logged out. The glass is removed and placed blocks are cleared.

## Commands (permission `rooms.admin`, ops by default)

`/rooms wand`, `/rooms create <name> <preset>`, `/rooms preset <name> <preset>`,
`/rooms list`, `/rooms stop <name>`, `/rooms delete <name>`

Settings are in `plugins/Rooms/config.yml`. To edit an arena, be in creative with `rooms.admin`.

## Known limit

If the server crashes mid-match (not a normal stop), the glass and placed blocks stay and need removing by hand.
